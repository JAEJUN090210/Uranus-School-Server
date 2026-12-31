package com.uranus.school.news;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.uranus.school.common.Person;

/** 앱이 알림으로 보여줄 소식 하나. 문장은 앱이 만든다. */
public record News(UUID id, Kind kind, OffsetDateTime createdAt, Detail detail) {

	public enum Kind {

		/** 새 시간표를 공개했다. */
		TIMETABLE_PUBLISHED,
		/** 대강을 배정했다. */
		SUBSTITUTION_ASSIGNED,
		/** 대강 교사를 바꿨다. */
		SUBSTITUTION_CHANGED,
		/** 대강을 취소했다. */
		SUBSTITUTION_CANCELLED,
		/** 대강을 신청했다. */
		SUBSTITUTION_REQUESTED,
		/** 대신할 교사가 수락해 관리자의 승인을 기다린다. */
		SUBSTITUTION_ACCEPTED,
		/** 대신할 교사가 거절했다. */
		SUBSTITUTION_REJECTED,
		/** 관리자가 대강 신청을 반려했다. */
		SUBSTITUTION_RETURNED,
		/** 그사이 시간표가 바뀌어 신청한 대강을 반영하지 못했다. */
		SUBSTITUTION_FAILED,
		/** 교체를 요청했다. */
		SWAP_REQUESTED,
		/** 상대 교사가 수락해 관리자의 승인을 기다린다. */
		SWAP_ACCEPTED,
		/** 상대 교사가 거절했다. */
		SWAP_REJECTED,
		/** 관리자가 반려했다. */
		SWAP_RETURNED,
		/** 교체를 시간표에 반영했다. */
		SWAP_APPLIED,
		/** 그사이 시간표가 바뀌어 교체를 반영하지 못했다. */
		SWAP_FAILED,
		/** 관리자가 반영한 교체를 되돌렸다. */
		SWAP_UNDONE,
		/** 보강을 신청해 관리자의 승인을 기다린다. */
		MAKEUP_REQUESTED,
		/** 관리자가 보강 신청을 반려했다. */
		MAKEUP_RETURNED,
		/** 그사이 시간표가 바뀌어 신청한 보강을 반영하지 못했다. */
		MAKEUP_FAILED,
		/** 보강을 넣었다. */
		MAKEUP_ADDED,
		/** 보강을 취소했다. */
		MAKEUP_CANCELLED,
		/** 정한 시간의 수업을 없앴다. */
		LESSONS_CLOSED,
		/** 없앤 수업을 되돌렸다. */
		LESSONS_REOPENED,
		/** 새 공지를 썼다. */
		NOTICE_POSTED

	}

	/**
	 * 종류마다 필요한 것만 있고 나머지는 null이다. 사유는 담지 않는다.
	 *
	 * @param lesson 대강이나 보강을 하는 수업, 교체를 요청한 교사의 수업
	 * @param other 교체할 상대 교사의 수업
	 * @param substitute 대강 교사
	 * @param former 바뀌기 전의 대강 교사
	 * @param effectiveFrom 시간표의 적용 시작일
	 * @param closure 없애거나 되돌린 수업의 시간
	 */
	public record Detail(Lesson lesson, Lesson other, Person substitute, Person former, LocalDate effectiveFrom,
			UUID noticeId, String title, Closure closure) {

		public static Detail timetable(LocalDate effectiveFrom) {
			return new Detail(null, null, null, null, effectiveFrom, null, null, null);
		}

		public static Detail notice(UUID id, String title) {
			return new Detail(null, null, null, null, null, id, title, null);
		}

		public static Detail substitution(Lesson lesson, Person substitute, Person former) {
			return new Detail(lesson, null, substitute, former, null, null, null, null);
		}

		public static Detail makeup(Lesson lesson) {
			return new Detail(lesson, null, null, null, null, null, null, null);
		}

		public static Detail swap(Lesson lesson, Lesson other) {
			return new Detail(lesson, other, null, null, null, null, null, null);
		}

		public static Detail closure(LocalDate date, Integer firstPeriod, Integer lastPeriod, List<String> classes) {
			return new Detail(null, null, null, null, null, null, null,
					new Closure(date, firstPeriod, lastPeriod, classes));
		}

		/** 학생에게는 교사 이름을 보내지 않는다. */
		Detail withoutPeople() {
			return new Detail(lesson == null ? null : lesson.withoutTeacher(), other == null ? null : other.withoutTeacher(),
					null, null, effectiveFrom, noticeId, title, closure);
		}

	}

	/** 수업 하나. teacher는 원래 담당 교사이고, 보강이면 보강하는 교사이다. */
	public record Lesson(LocalDate date, int period, int length, List<String> classes, String name, Person teacher) {

		Lesson withoutTeacher() {
			return new Lesson(date, period, length, classes, name, null);
		}

	}

	/**
	 * 수업하지 않는 시간. 하루 전체면 교시가 null이다.
	 *
	 * @param classes "1-2"나 학년 전체인 "1". 학교 전체면 비어 있다.
	 */
	public record Closure(LocalDate date, Integer firstPeriod, Integer lastPeriod, List<String> classes) {
	}

	/**
	 * 소식을 받는 사람.
	 *
	 * @param classes "1-2"나 학년 전체인 "1"의 학생
	 */
	public record Audience(boolean allTeachers, boolean admins, boolean allStudents, List<UUID> teachers,
			List<String> classes) {

		public static final Audience EVERYONE = new Audience(true, false, true, List.of(), List.of());

		public static final Audience ADMINS = new Audience(false, true, false, List.of(), List.of());

		public static final Audience ALL_STUDENTS = new Audience(false, false, true, List.of(), List.of());

		public static Audience teachers(List<UUID> ids) {
			return new Audience(false, false, false, ids, List.of());
		}

		public static Audience students(List<String> classes) {
			return new Audience(false, false, false, List.of(), classes);
		}

		public Audience and(Audience other) {
			return new Audience(allTeachers || other.allTeachers, admins || other.admins,
					allStudents || other.allStudents, join(teachers, other.teachers), join(classes, other.classes));
		}

		private static <T> List<T> join(List<T> a, List<T> b) {
			return Stream.concat(a.stream(), b.stream()).distinct().toList();
		}

	}

}
