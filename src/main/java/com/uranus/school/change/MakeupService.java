package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.uranus.school.change.DayPlan.Placed;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.news.News.Audience;
import com.uranus.school.news.News.Detail;
import com.uranus.school.news.News.Kind;
import com.uranus.school.news.News.Lesson;
import com.uranus.school.news.NewsWriter;

import org.springframework.stereotype.Service;

/** 빈 시간에 수업을 더하고 취소한다. 학교 범위에서 호출해야 한다. */
@Service
class MakeupService {

	/** 기간을 정하지 않으면 오늘부터 이만큼 본다. */
	private static final int WEEKS = 4;

	private final MakeupRepository makeups;

	private final DayPlanRepository plans;

	private final LessonTimes times;

	private final SubstitutionRepository teachers;

	private final NewsWriter news;

	MakeupService(MakeupRepository makeups, DayPlanRepository plans, LessonTimes times, SubstitutionRepository teachers,
			NewsWriter news) {
		this.makeups = makeups;
		this.plans = plans;
		this.times = times;
		this.teachers = teachers;
		this.news = news;
	}

	List<Makeup> list(LocalDate from, LocalDate to) {
		DateRange range = DateRange.of(from, to, WEEKS);
		return makeups.list(range.from(), range.to());
	}

	List<Makeup> listOf(UUID accountId, LocalDate from, LocalDate to) {
		DateRange range = DateRange.of(from, to, WEEKS);
		return makeups.listOf(accountId, range.from(), range.to());
	}

	Makeup add(Makeup.Input input) {
		UUID classId = check(input).classId();
		String reason = input.reason() == null || input.reason().isBlank() ? null : input.reason().strip();
		return tell(Kind.MAKEUP_ADDED, require(makeups.insert(classId, input, reason)));
	}

	/** 넣을 수 있는 보강. */
	record Checked(UUID classId, Placed lesson) {
	}

	/** 반, 교사, 교실이 모두 비어 있는지 확인한다. 같은 학기의 다른 변경은 이 일이 끝날 때까지 기다린다. */
	Checked check(Makeup.Input input) {
		LocalDate date = input.date();
		plans.lockTerm(date);
		UUID term = times.requireUpcoming(date, input.period(), input.lastPeriod());
		if (!times.isPublished(date)) {
			throw ApiException.invalid("아직 시간표를 공개하지 않은 날입니다.");
		}
		UUID classId = makeups.classOf(term, input.grade(), input.number())
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!teachers.isActive(input.teacherId())) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		Set<UUID> teacher = Set.of(input.teacherId());
		Placed lesson = new Placed(null, date, false, true, false, times.startOf(date, input.period()), input.period(),
				input.lastPeriod() - input.period() + 1, term, List.of(input.grade() + "-" + input.number()), 1,
				input.roomId() == null ? Set.of() : Set.of(input.roomId()), teacher, teacher);
		requireFree(plans.plan(date, date), lesson, input);
		return new Checked(classId, lesson);
	}

	void cancel(UUID id) {
		plans.lockTerm(require(id).date());
		Makeup makeup = require(id);
		times.requireNotStarted(makeup.date(), makeup.period());
		makeups.delete(id);
		tell(Kind.MAKEUP_CANCELLED, makeup);
	}

	private static void requireFree(DayPlan plan, Placed lesson, Makeup.Input input) {
		plan.others(lesson).forEach(other -> {
			if (other.classes().containsAll(lesson.classes())) {
				throw new ApiException(ErrorCode.CLASS_BUSY);
			}
			if (other.teachers().contains(input.teacherId())) {
				throw ApiException.teacherBusy(String.join(", ", other.classes()));
			}
			if (input.roomId() != null && other.rooms().contains(input.roomId())) {
				throw ApiException.roomBusy(String.join(", ", other.classes()));
			}
		});
		if (plan.isUnavailable(input.teacherId(), lesson)) {
			throw new ApiException(ErrorCode.TEACHER_UNAVAILABLE);
		}
	}

	/** 그 교사와 반에 알린다. 사유는 담지 않는다. */
	private Makeup tell(Kind kind, Makeup item) {
		List<String> classes = List.of(item.schoolClass());
		news.write(kind, Audience.teachers(List.of(item.teacher().id())).and(Audience.students(classes)),
				Detail.makeup(
						new Lesson(item.date(), item.period(), item.length(), classes, item.lesson(), item.teacher())));
		return item;
	}

	private Makeup require(UUID id) {
		return makeups.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

}
