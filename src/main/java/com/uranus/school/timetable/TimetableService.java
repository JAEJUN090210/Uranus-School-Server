package com.uranus.school.timetable;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.uranus.school.change.TimetableReplacement;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.excel.ExcelWriter;
import com.uranus.school.masterdata.Lesson;
import com.uranus.school.masterdata.LessonRepository;
import com.uranus.school.masterdata.SchoolClass;
import com.uranus.school.masterdata.Slot;
import com.uranus.school.masterdata.Teacher;
import com.uranus.school.masterdata.TeacherRepository;
import com.uranus.school.masterdata.Term;
import com.uranus.school.masterdata.TermRepository;
import com.uranus.school.news.News.Audience;
import com.uranus.school.news.News.Detail;
import com.uranus.school.news.News.Kind;
import com.uranus.school.news.NewsWriter;

/** 시간표 초안을 만들고 고치고 공개한다. 학교 범위에서 호출해야 한다. */
@Service
class TimetableService {

	private static final Clock CLOCK = Clock.system(ZoneId.of("Asia/Seoul"));

	private static final int MAX_PERIODS = 10;

	private final TermRepository terms;

	private final LessonRepository lessons;

	private final TeacherRepository teachers;

	private final TimetableRepository timetables;

	private final GenerationQueue queue;

	private final ConditionsLoader conditions;

	private final TimetableExcel excel;

	private final TimetableReplacement replacement;

	private final NewsWriter news;

	TimetableService(TermRepository terms, LessonRepository lessons, TeacherRepository teachers,
			TimetableRepository timetables, GenerationQueue queue, ConditionsLoader conditions,
			TimetableExcel excel, TimetableReplacement replacement, NewsWriter news) {
		this.terms = terms;
		this.lessons = lessons;
		this.teachers = teachers;
		this.timetables = timetables;
		this.queue = queue;
		this.conditions = conditions;
		this.excel = excel;
		this.replacement = replacement;
		this.news = news;
	}

	List<Timetable> list(UUID termId) {
		requireTerm(termId);
		return timetables.list(termId);
	}

	/** 저장하지 않고 기초 자료만 검사한다. */
	Precheck precheck(UUID schoolId, UUID termId) {
		requireTerm(termId);
		List<SchoolClass> classes = terms.classes(termId);
		List<Unit> units = new ArrayList<>();
		for (Lesson lesson : lessons.list(termId)) {
			Set<UUID> teacherIds = lesson.sections()
				.stream()
				.flatMap(section -> section.teacherIds().stream())
				.collect(Collectors.toSet());
			Set<UUID> roomIds = lesson.sections()
				.stream()
				.map(Lesson.Section::roomId)
				.filter(room -> room != null)
				.collect(Collectors.toSet());
			for (int i = 0; i < lesson.blocks().size(); i++) {
				int block = i;
				Slot fixed = lesson.fixedSlots()
					.stream()
					.filter(slot -> slot.block() == block)
					.map(slot -> new Slot(slot.day(), slot.period()))
					.findFirst()
					.orElse(null);
				units.add(new Unit(UUID.randomUUID(), lesson.id(), lesson.blocks().get(i),
						Set.copyOf(lesson.classIds()), teacherIds, roomIds, Set.of(), fixed, fixed, fixed != null));
			}
		}
		return precheck(units, classes, conditions.load(schoolId, termId));
	}

	private Precheck precheck(List<Unit> units, List<SchoolClass> classes, Conditions conditions) {
		Set<UUID> inactive = teachers.list()
			.stream()
			.filter(teacher -> !teacher.active())
			.map(Teacher::id)
			.collect(Collectors.toSet());
		return Precheck.run(units, conditions, classes.stream().map(SchoolClass::id).collect(Collectors.toSet()),
				inactive);
	}

	/** 초안을 만들어 자동 편성 대기열에 넣는다. */
	Timetable generate(UUID schoolId, UUID termId, TimetableController.Generate request) {
		terms.findForUpdate(termId).orElseThrow(TimetableService::notFound);
		if (timetables.isGenerating()) {
			throw new ApiException(ErrorCode.GENERATION_IN_PROGRESS);
		}
		if (request.keepPinnedFrom() != null) {
			timetables.find(request.keepPinnedFrom())
				.filter(source -> source.termId().equals(termId))
				.orElseThrow(TimetableService::notFound);
		}
		UUID id = timetables.insert(termId, request.name().strip(), request.minutesOrDefault(),
				request.weightsOrDefault(), Timetable.Status.QUEUED);
		timetables.copyLessonsFromTerm(id, termId);
		if (request.keepPinnedFrom() != null) {
			timetables.copyPinnedBlocks(id, request.keepPinnedFrom());
		}
		Precheck precheck = precheck(timetables.content(id).units(), terms.classes(termId),
				conditions.load(schoolId, termId));
		if (!precheck.errors().isEmpty()) {
			// 예외가 트랜잭션을 되돌리므로 초안은 남지 않는다.
			throw ApiException.withIssues(ErrorCode.NOT_SCHEDULABLE, precheck.errors());
		}
		return timetables.find(id).orElseThrow();
	}

	Timetable.Detail detail(UUID schoolId, UUID id) {
		Timetable timetable = require(id);
		var content = timetables.content(id);
		if (timetable.isGenerating()) {
			return new Timetable.Detail(timetable, content.lessons(), List.of(), List.of());
		}
		return new Timetable.Detail(timetable, content.lessons(),
				TimetableChecker.violations(content.units(), conditions.load(schoolId, timetable.termId())),
				TimetableChecker.warnings(content.units()));
	}

	ExcelWriter excel(UUID id) {
		Timetable timetable = require(id);
		if (timetable.isGenerating()) {
			throw new ApiException(ErrorCode.GENERATION_IN_PROGRESS);
		}
		return excel.write(timetable, timetables.content(id).lessons());
	}

	Timetable stop(UUID id) {
		requireForUpdate(id);
		queue.requestStop(id);
		return require(id);
	}

	Timetable rename(UUID id, String name) {
		requireForUpdate(id);
		timetables.rename(id, name.strip());
		return require(id);
	}

	/** 공개한 시간표를 고치려면 복사한 초안을 고쳐 새로 공개한다. */
	Timetable copy(UUID id, String name) {
		Timetable source = requireForUpdate(id);
		if (source.isGenerating()) {
			throw new ApiException(ErrorCode.GENERATION_IN_PROGRESS);
		}
		UUID copyId = timetables.insert(source.termId(), name.strip(), source.minutes(), source.weights(),
				Timetable.Status.DONE);
		timetables.copyLessonsFromTimetable(copyId, id);
		return require(copyId);
	}

	void delete(UUID id) {
		requireEditable(id);
		timetables.delete(id);
	}

	/** 충돌이 생겨도 옮길 수 있다. 여러 번에 나눠 고치는 도중에는 잠시 겹칠 수밖에 없기 때문이다. */
	void move(UUID id, List<TimetableController.Move> moves) {
		requireEditable(id);
		Map<UUID, Unit> units = timetables.content(id)
			.units()
			.stream()
			.collect(Collectors.toMap(Unit::id, Function.identity()));
		for (TimetableController.Move move : moves) {
			Unit unit = units.get(move.blockId());
			if (unit == null) {
				throw notFound();
			}
			Slot slot = move.slot();
			if (slot != null && slot.period() + unit.length() - 1 > MAX_PERIODS) {
				throw ApiException.invalid("그 자리에는 수업을 놓을 수 없습니다.");
			}
			if (slot == null && move.pinned()) {
				throw ApiException.invalid("놓지 않은 수업은 고정할 수 없습니다.");
			}
			timetables.moveBlock(id, unit.id(), slot, move.pinned());
		}
	}

	List<TimetableChecker.Option> options(UUID schoolId, UUID id, UUID blockId) {
		Timetable timetable = require(id);
		List<Unit> units = timetables.content(id).units();
		Unit moving = units.stream()
			.filter(unit -> unit.id().equals(blockId))
			.findFirst()
			.orElseThrow(TimetableService::notFound);
		return TimetableChecker.options(units, moving, conditions.load(schoolId, timetable.termId()));
	}

	/** cancelChanges가 false이면, 취소될 보강이나 교체가 있을 때 목록을 알리고 공개하지 않는다. */
	Timetable publish(UUID schoolId, UUID id, LocalDate effectiveFrom, boolean cancelChanges) {
		UUID termId = require(id).termId();
		Term term = terms.findForUpdate(termId).orElseThrow();
		requireEditable(id);
		if (effectiveFrom.isBefore(term.startsOn()) || effectiveFrom.isAfter(term.endsOn())) {
			throw ApiException.invalid("적용 시작일은 학기 안의 날짜여야 합니다.");
		}
		// 이미 지난 날의 기록이 바뀌지 않게 한다. 처음 공개할 때는 학기 시작일부터 적용할 수 있다.
		if (effectiveFrom.isBefore(LocalDate.now(CLOCK)) && timetables.hasPublished(termId)) {
			throw ApiException.invalid("적용 시작일은 오늘 이후여야 합니다.");
		}
		List<Issue> violations = TimetableChecker.violations(timetables.content(id).units(),
				conditions.load(schoolId, termId));
		if (!violations.isEmpty()) {
			throw ApiException.withIssues(ErrorCode.NOT_PUBLISHABLE, violations);
		}
		timetables.publish(id, termId, effectiveFrom);
		replacement.cancelOrphans(termId, cancelChanges);
		news.write(Kind.TIMETABLE_PUBLISHED, Audience.EVERYONE, Detail.timetable(effectiveFrom));
		return require(id);
	}

	/** 아직 적용되지 않은 시간표만 공개를 취소할 수 있다. */
	Timetable unpublish(UUID id, boolean cancelChanges) {
		terms.findForUpdate(require(id).termId());
		Timetable timetable = requireForUpdate(id);
		if (timetable.effectiveFrom() == null || !timetable.effectiveFrom().isAfter(LocalDate.now(CLOCK))) {
			throw ApiException.invalid("이미 적용된 시간표는 공개를 취소할 수 없습니다.");
		}
		timetables.unpublish(id);
		replacement.cancelOrphans(timetable.termId(), cancelChanges);
		return require(id);
	}

	private void requireEditable(UUID id) {
		Timetable timetable = requireForUpdate(id);
		if (timetable.isGenerating()) {
			throw new ApiException(ErrorCode.GENERATION_IN_PROGRESS);
		}
		if (timetable.effectiveFrom() != null) {
			throw new ApiException(ErrorCode.TIMETABLE_PUBLISHED);
		}
	}

	private Timetable require(UUID id) {
		return timetables.find(id).orElseThrow(TimetableService::notFound);
	}

	private Timetable requireForUpdate(UUID id) {
		return timetables.findForUpdate(id).orElseThrow(TimetableService::notFound);
	}

	private void requireTerm(UUID termId) {
		terms.find(termId).orElseThrow(TimetableService::notFound);
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND);
	}

}
