package com.uranus.school.timetable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.springframework.stereotype.Component;

import com.uranus.school.excel.ExcelWriter;
import com.uranus.school.masterdata.RoomRepository;
import com.uranus.school.masterdata.Schedule;
import com.uranus.school.masterdata.SchoolClass;
import com.uranus.school.masterdata.Slot;
import com.uranus.school.masterdata.SubjectRepository;
import com.uranus.school.masterdata.Teacher;
import com.uranus.school.masterdata.TeacherRepository;
import com.uranus.school.masterdata.TermRepository;

/** 시간표를 게시하거나 나눠 줄 수 있는 엑셀로 만든다. 학교 범위에서 호출해야 한다. */
@Component
class TimetableExcel {

	private static final List<String> DAYS = List.of("월", "화", "수", "목", "금");

	private final TermRepository terms;

	private final TeacherRepository teachers;

	private final SubjectRepository subjects;

	private final RoomRepository rooms;

	TimetableExcel(TermRepository terms, TeacherRepository teachers, SubjectRepository subjects,
			RoomRepository rooms) {
		this.terms = terms;
		this.teachers = teachers;
		this.subjects = subjects;
		this.rooms = rooms;
	}

	ExcelWriter write(Timetable timetable, List<Timetable.Lesson> lessons) {
		Schedule schedule = terms.schedule(timetable.termId());
		List<SchoolClass> classes = terms.classes(timetable.termId());
		Map<UUID, String> names = new HashMap<>();
		classes.forEach(schoolClass -> names.put(schoolClass.id(), schoolClass.grade() + "-" + schoolClass.number()));
		Map<UUID, String> shortNames = new HashMap<>();
		subjects.list().forEach(subject -> {
			names.put(subject.id(), subject.name());
			shortNames.put(subject.id(), subject.shortName());
		});
		rooms.list().forEach(room -> names.put(room.id(), room.name()));
		List<Teacher> allTeachers = teachers.list();
		allTeachers.forEach(teacher -> names.put(teacher.id(), teacher.displayName()));

		Map<UUID, Map<Slot, List<String>>> byClass = new HashMap<>();
		Map<UUID, Map<Slot, List<String>>> byTeacher = new HashMap<>();
		Map<UUID, Map<Slot, List<String>>> overview = new HashMap<>();
		int lastPeriod = schedule.periods().size();
		for (Timetable.Lesson lesson : lessons) {
			for (Timetable.Block block : lesson.blocks()) {
				if (block.day() == null) {
					continue;
				}
				for (int offset = 0; offset < block.length(); offset++) {
					Slot slot = new Slot(block.day(), block.period() + offset);
					lastPeriod = Math.max(lastPeriod, slot.period());
					String forClass = classCell(lesson, names);
					lesson.classIds().forEach(id -> put(byClass, id, slot, forClass));
					for (Timetable.Section section : lesson.sections()) {
						String who = lesson.classIds().size() == 1 ? names.get(lesson.classIds().getFirst())
								: lesson.name();
						String room = names.get(section.roomId());
						String forTeacher = who + "\n" + names.get(section.subjectId()) + (room == null ? "" : "\n" + room);
						String brief = who + "\n" + shortNames.get(section.subjectId());
						section.teacherIds().forEach(id -> {
							put(byTeacher, id, slot, forTeacher);
							put(overview, id, slot, brief);
						});
					}
				}
			}
		}
		List<Teacher> teaching = allTeachers.stream().filter(teacher -> byTeacher.containsKey(teacher.id())).toList();

		ExcelWriter writer = new ExcelWriter();
		weekly(writer, "학급별", timetable, schedule, lastPeriod, classes.stream()
			.map(schoolClass -> new Owner(schoolClass.grade() + "학년 " + schoolClass.number() + "반",
					byClass.getOrDefault(schoolClass.id(), Map.of())))
			.toList());
		weekly(writer, "교사별", timetable, schedule, lastPeriod, teaching.stream()
			.map(teacher -> new Owner(teacher.displayName() + " 선생님", byTeacher.get(teacher.id())))
			.toList());
		overview(writer, timetable, lastPeriod, teaching, overview);
		return writer;
	}

	private record Owner(String title, Map<Slot, List<String>> cells) {
	}

	/** 한 장에 하나씩 인쇄되도록 주간 시간표를 차례로 놓는다. */
	private static void weekly(ExcelWriter writer, String name, Timetable timetable, Schedule schedule, int lastPeriod,
			List<Owner> owners) {
		XSSFSheet sheet = writer.sheet(name);
		sheet.setColumnWidth(0, 14 * 256);
		for (int day = 1; day <= DAYS.size(); day++) {
			sheet.setColumnWidth(day, 22 * 256);
		}
		fitToWidth(sheet, PrintSetup.A4_PAPERSIZE);
		List<String> header = new ArrayList<>(List.of("교시"));
		header.addAll(DAYS);
		int row = 0;
		for (Owner owner : owners) {
			if (row > 0) {
				sheet.setRowBreak(row - 1);
			}
			writer.row(sheet, row, List.of(owner.title() + " 시간표 - " + timetable.name()), writer.titleStyle());
			sheet.addMergedRegion(new CellRangeAddress(row, row, 0, DAYS.size()));
			writer.row(sheet, row + 1, header, writer.headerStyle());
			for (int period = 1; period <= lastPeriod; period++) {
				List<String> values = new ArrayList<>(List.of(periodLabel(schedule, period)));
				for (int day = 1; day <= DAYS.size(); day++) {
					values.add(String.join("\n", owner.cells().getOrDefault(new Slot(day, period), List.of())));
				}
				writer.row(sheet, row + 1 + period, values, writer.cellStyle());
				int lines = values.stream().mapToInt(value -> (int) value.lines().count()).max().orElse(1);
				sheet.getRow(row + 1 + period).setHeightInPoints(Math.min(400, Math.max(56, lines * 17f + 5)));
			}
			row += lastPeriod + 3;
		}
	}

	/** 교사마다 한 줄씩, 일주일 전체를 한눈에 본다. */
	private static void overview(ExcelWriter writer, Timetable timetable, int lastPeriod, List<Teacher> teachers,
			Map<UUID, Map<Slot, List<String>>> cells) {
		XSSFSheet sheet = writer.sheet("전체 교사");
		fitToWidth(sheet, PrintSetup.A3_PAPERSIZE);
		int columns = DAYS.size() * lastPeriod;
		sheet.setColumnWidth(0, 16 * 256);
		for (int i = 1; i <= columns; i++) {
			sheet.setColumnWidth(i, 8 * 256);
		}
		sheet.setColumnWidth(columns + 1, 7 * 256);
		writer.row(sheet, 0, List.of("전체 교사 시간표 - " + timetable.name()), writer.titleStyle());
		sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, columns + 1));
		List<String> days = new ArrayList<>(List.of("교사"));
		List<String> periods = new ArrayList<>(List.of(""));
		for (String day : DAYS) {
			days.add(day);
			days.addAll(Collections.nCopies(Math.max(0, lastPeriod - 1), ""));
			for (int period = 1; period <= lastPeriod; period++) {
				periods.add(String.valueOf(period));
			}
		}
		days.add("시수");
		periods.add("");
		writer.row(sheet, 1, days, writer.headerStyle());
		writer.row(sheet, 2, periods, writer.headerStyle());
		sheet.addMergedRegion(new CellRangeAddress(1, 2, 0, 0));
		sheet.addMergedRegion(new CellRangeAddress(1, 2, columns + 1, columns + 1));
		if (lastPeriod > 1) {
			for (int day = 0; day < DAYS.size(); day++) {
				sheet.addMergedRegion(new CellRangeAddress(1, 1, day * lastPeriod + 1, (day + 1) * lastPeriod));
			}
		}
		for (int i = 0; i < teachers.size(); i++) {
			Map<Slot, List<String>> own = cells.get(teachers.get(i).id());
			List<String> values = new ArrayList<>(List.of(teachers.get(i).displayName()));
			for (int day = 1; day <= DAYS.size(); day++) {
				for (int period = 1; period <= lastPeriod; period++) {
					values.add(String.join("\n", own.getOrDefault(new Slot(day, period), List.of())));
				}
			}
			values.add(String.valueOf(own.size()));
			writer.row(sheet, i + 3, values, writer.cellStyle());
			int lines = values.stream().mapToInt(value -> (int) value.lines().count()).max().orElse(1);
			sheet.getRow(i + 3).setHeightInPoints(Math.min(400, Math.max(38, lines * 17f + 4)));
		}
		sheet.createFreezePane(1, 3);
		sheet.setRepeatingRows(new CellRangeAddress(1, 2, -1, -1));
	}

	private static void fitToWidth(XSSFSheet sheet, short paper) {
		sheet.setFitToPage(true);
		sheet.setAutobreaks(true);
		sheet.setHorizontallyCenter(true);
		PrintSetup setup = sheet.getPrintSetup();
		setup.setPaperSize(paper);
		setup.setLandscape(true);
		setup.setFitWidth((short) 1);
		setup.setFitHeight((short) 0);
	}

	private static String periodLabel(Schedule schedule, int period) {
		if (period > schedule.periods().size()) {
			return period + "교시";
		}
		Schedule.Period time = schedule.periods().get(period - 1);
		return period + "교시\n" + time.startsAt() + "~" + time.endsAt();
	}

	/** 이동수업은 묶음 이름 아래에 분반을 모두 적는다. */
	private static String classCell(Timetable.Lesson lesson, Map<UUID, String> names) {
		BiFunction<Timetable.Section, String, String> describe = (section, separator) -> java.util.stream.Stream
			.of(names.get(section.subjectId()), join(section.teacherIds(), names), names.get(section.roomId()))
			.filter(Objects::nonNull)
			.collect(Collectors.joining(separator));
		if (lesson.sections().size() == 1) {
			return describe.apply(lesson.sections().getFirst(), "\n");
		}
		return "[" + lesson.name() + "]\n"
				+ lesson.sections().stream().map(section -> describe.apply(section, " ")).collect(Collectors.joining("\n"));
	}

	private static String join(List<UUID> ids, Map<UUID, String> names) {
		return ids.stream().map(names::get).collect(Collectors.joining(", "));
	}

	private static void put(Map<UUID, Map<Slot, List<String>>> cells, UUID id, Slot slot, String text) {
		cells.computeIfAbsent(id, key -> new HashMap<>()).computeIfAbsent(slot, key -> new ArrayList<>()).add(text);
	}

}
