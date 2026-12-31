package com.uranus.school.push;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.uranus.school.news.News.Closure;
import com.uranus.school.news.News.Detail;
import com.uranus.school.news.News.Kind;
import com.uranus.school.news.News.Lesson;
import com.uranus.school.push.PushQueue.Item;

/**
 * 푸시에 적을 문장. PC 앱의 알림과 같게 쓰되, 잠금 화면에 보이고 Google을 거치므로 교사 이름은 적지 않는다.
 *
 * @param channel 앱이 만들어 둔 알림의 종류
 * @param data 알림을 누르면 열 곳. open은 WEEK, REQUESTS, NOTICE 중 하나이다.
 */
record PushText(String title, String body, String channel, Map<String, String> data) {

	private static final List<String> DAYS = List.of("월", "화", "수", "목", "금", "토", "일");

	private record Words(String title, String body) {
	}

	/** @param teacherId 받는 교사. 학생과 수업을 맡지 않은 관리자는 null이다. */
	static PushText of(Item news, boolean student, UUID teacherId) {
		Words words = words(news.kind(), news.detail(), student, teacherId);
		return new PushText(words.title(), words.body(), news.kind() == Kind.NOTICE_POSTED ? "notice" : "timetable",
				data(news, student));
	}

	private static Map<String, String> data(Item news, boolean student) {
		Detail detail = news.detail();
		Map<String, String> data = new TreeMap<>(Map.of("id", news.id().toString()));
		if (news.kind() == Kind.NOTICE_POSTED) {
			data.put("open", "NOTICE");
			data.put("noticeId", detail.noticeId().toString());
			return data;
		}
		LocalDate date = detail.effectiveFrom() != null ? detail.effectiveFrom()
				: detail.lesson() != null ? detail.lesson().date() : detail.closure().date();
		data.put("open", student || changesTimetable(news.kind()) ? "WEEK" : "REQUESTS");
		data.put("date", date.toString());
		return data;
	}

	/** 시간표가 달라졌으면 그 주를, 답하거나 확인할 것이면 목록을 연다. */
	private static boolean changesTimetable(Kind kind) {
		return switch (kind) {
			case TIMETABLE_PUBLISHED, SUBSTITUTION_ASSIGNED, SUBSTITUTION_CHANGED, SUBSTITUTION_CANCELLED, SWAP_APPLIED,
					SWAP_UNDONE, MAKEUP_ADDED, MAKEUP_CANCELLED, LESSONS_CLOSED, LESSONS_REOPENED ->
				true;
			default -> false;
		};
	}

	private static Words words(Kind kind, Detail detail, boolean student, UUID teacherId) {
		if (student && detail.lesson() != null && detail.other() == null) {
			// 학생에게는 대강과 보강도 교체라고만 알린다.
			boolean cancelled = kind == Kind.SUBSTITUTION_CANCELLED || kind == Kind.MAKEUP_CANCELLED;
			return lesson(cancelled ? "수업 교체가 취소됐어요" : "수업이 교체됐어요", detail, " 수업이에요.", true);
		}
		return switch (kind) {
			case TIMETABLE_PUBLISHED -> new Words("새 시간표가 공개됐어요", date(detail.effectiveFrom()) + "부터 적용돼요.");
			case NOTICE_POSTED -> new Words("새 공지가 있어요", detail.title());
			case LESSONS_CLOSED -> new Words("없어진 수업이 있어요", time(detail.closure(), student) + " 수업을 하지 않아요.");
			case LESSONS_REOPENED -> new Words("없어진 수업을 다시 해요", time(detail.closure(), student) + " 수업이에요.");
			case SWAP_REQUESTED -> swap("수업 교체 요청이 왔어요", detail, student);
			case SWAP_ACCEPTED -> swap("승인할 수업 교체가 있어요", detail, student);
			case SWAP_REJECTED -> swap("교체 요청이 거절됐어요", detail, student);
			case SWAP_RETURNED -> swap("교체 요청이 반려됐어요", detail, student);
			case SWAP_APPLIED -> swap("수업이 교체됐어요", detail, student);
			case SWAP_FAILED -> swap("시간표가 바뀌어서 교체하지 못했어요", detail, student);
			case SWAP_UNDONE -> swap("수업 교체가 취소됐어요", detail, student);
			case SUBSTITUTION_REQUESTED -> lesson("대강을 부탁받았어요", detail, " 수업이에요.");
			case SUBSTITUTION_ACCEPTED -> lesson("승인할 대강 신청이 있어요", detail, " 수업이에요.");
			case SUBSTITUTION_REJECTED -> lesson("대강 신청이 거절됐어요", detail, " 수업이에요.");
			case SUBSTITUTION_RETURNED -> lesson("대강 신청이 반려됐어요", detail, " 수업이에요.");
			case SUBSTITUTION_FAILED -> lesson("시간표가 바뀌어서 대강을 반영하지 못했어요", detail, " 수업이에요.");
			case MAKEUP_REQUESTED -> lesson("승인할 보강 신청이 있어요", detail, " 수업이에요.");
			case MAKEUP_RETURNED -> lesson("보강 신청이 반려됐어요", detail, " 수업이에요.");
			case MAKEUP_FAILED -> lesson("시간표가 바뀌어서 보강을 반영하지 못했어요", detail, " 수업이에요.");
			case MAKEUP_ADDED -> lesson("보강이 생겼어요", detail, " 수업이에요.");
			case MAKEUP_CANCELLED -> lesson("보강이 취소됐어요", detail, " 수업을 하지 않아요.");
			case SUBSTITUTION_CANCELLED -> lesson("대강이 취소됐어요", detail, " 수업은 원래대로 해요.");
			case SUBSTITUTION_ASSIGNED, SUBSTITUTION_CHANGED -> {
				if (detail.substitute().id().equals(teacherId)) {
					yield lesson("대강을 맡게 됐어요", detail, " 수업을 대신 해요.");
				}
				if (detail.former() != null && detail.former().id().equals(teacherId)) {
					yield lesson("맡은 대강이 없어졌어요", detail, " 수업은 다른 선생님이 해요.");
				}
				yield lesson(detail.former() == null ? "대강이 배정됐어요" : "대강 선생님이 바뀌었어요", detail,
						" 수업을 다른 선생님이 대신 해요.");
			}
		};
	}

	private static Words lesson(String title, Detail detail, String ending) {
		return lesson(title, detail, ending, false);
	}

	/** 학생에게는 자기 반의 소식만 가므로 반을 적지 않는다. */
	private static Words lesson(String title, Detail detail, String ending, boolean student) {
		Lesson lesson = detail.lesson();
		String classes = student ? "" : String.join(", ", lesson.classes()) + " ";
		return new Words(title, place(lesson) + " " + classes + lesson.name() + ending);
	}

	private static Words swap(String title, Detail detail, boolean student) {
		Lesson mine = detail.lesson();
		Lesson other = detail.other();
		return new Words(title, (student ? "" : String.join(", ", mine.classes()) + " ") + place(mine) + " " + mine.name()
				+ " ↔ " + place(other) + " " + other.name());
	}

	/** "3월 16일 화 3~4교시 1학년", 하루 전체면 "3월 16일 화". */
	private static String time(Closure closure, boolean student) {
		String periods = closure.firstPeriod() == null ? "" : periods(closure.firstPeriod(), closure.lastPeriod());
		String classes = student ? ""
				: closure.classes()
					.stream()
					.map(name -> name.contains("-") ? name : name + "학년")
					.collect(Collectors.joining(", "));
		return Stream.of(day(closure.date()), periods, classes)
			.filter(part -> !part.isEmpty())
			.collect(Collectors.joining(" "));
	}

	private static String place(Lesson lesson) {
		return day(lesson.date()) + " " + periods(lesson.period(), lesson.period() + lesson.length() - 1);
	}

	private static String periods(int first, int last) {
		return first + (last > first ? "~" + last : "") + "교시";
	}

	private static String day(LocalDate date) {
		return date(date) + " " + DAYS.get(date.getDayOfWeek().getValue() - 1);
	}

	private static String date(LocalDate date) {
		return date.getMonthValue() + "월 " + date.getDayOfMonth() + "일";
	}

}
