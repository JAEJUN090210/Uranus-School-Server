package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.uranus.school.change.DayPlan.Placed;
import com.uranus.school.change.Swap.Side;
import com.uranus.school.change.Swap.Status;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ClassTarget;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.masterdata.TermRepository;
import com.uranus.school.news.News.Audience;
import com.uranus.school.news.News.Detail;
import com.uranus.school.news.News.Kind;
import com.uranus.school.news.NewsWriter;

import org.springframework.stereotype.Service;

/** 정한 시간의 수업을 없애고 되돌린다. 학교 범위에서 호출해야 한다. */
@Service
class ClosureService {

	private static final int WEEKS = 26;

	private final ClosureRepository closures;

	private final DayPlanRepository plans;

	private final SubstitutionRepository substitutions;

	private final SwapRepository swaps;

	private final SwapService swapService;

	private final LostChanges lost;

	private final MakeupRepository makeups;

	private final LessonTimes times;

	private final TermRepository terms;

	private final NewsWriter news;

	ClosureService(ClosureRepository closures, DayPlanRepository plans, SubstitutionRepository substitutions,
			SwapRepository swaps, SwapService swapService, LostChanges lost, MakeupRepository makeups, LessonTimes times,
			TermRepository terms, NewsWriter news) {
		this.closures = closures;
		this.plans = plans;
		this.substitutions = substitutions;
		this.swaps = swaps;
		this.swapService = swapService;
		this.lost = lost;
		this.makeups = makeups;
		this.times = times;
		this.terms = terms;
		this.news = news;
	}

	List<Closure> list(LocalDate from, LocalDate to) {
		DateRange range = DateRange.of(from, to, WEEKS);
		return closures.list(range.from(), range.to());
	}

	Closure close(Closure.Input input) {
		LocalDate date = input.date();
		plans.lockTerm(date);
		UUID term = requireTime(input);
		List<ClassTarget> targets = input.wholeSchool() ? List.of()
				: terms.requireTargets(term, input.targets(), "수업을 하지 않을 학년이나 반을 골라 주세요.");
		DayPlan before = plans.plan(date, date);
		Closure closure = require(closures.insert(input, targets));
		DayPlan after = plans.plan(date, date);
		// 이동수업은 듣는 반이 하나라도 남으면 듣는 반만 줄어든다. 보강은 삭제한 시간에도 넣을 수 있으므로 따로 찾는다.
		List<Placed> changed = before.lessons()
			.stream()
			.filter(item -> isMakeupIn(closure, item) || !after.lessons().contains(item))
			.toList();
		List<Swap> lostSwaps = swaps.active(date)
			.stream()
			.filter(swap -> Stream.of(swap.requester(), swap.peer()).anyMatch(side -> isIn(changed, side)))
			.toList();
		lost.cancel(
				changed.stream()
					.filter(item -> !item.makeup() && after.find(item.blockId(), item.originalDate()).isEmpty())
					.flatMap(item -> substitutions.listOfLesson(item.blockId(), item.originalDate()).stream())
					.toList(),
				lostSwaps,
				changed.stream()
					.filter(Placed::makeup)
					.flatMap(item -> makeups.find(item.blockId()).stream())
					.toList(),
				input.cancelChanges(), "그 시간의 수업이 없어져 취소되었습니다.");
		lostSwaps.stream().filter(swap -> swap.status() == Status.APPLIED).forEach(this::requireRoomToReturn);
		tell(Kind.LESSONS_CLOSED, closure, changed);
		lostSwaps.forEach(swapService::tellCancelled);
		return closure;
	}

	/** 다시 하게 된 수업이 그사이 넣은 다른 수업과 겹치면 되돌릴 수 없다. */
	void reopen(UUID id) {
		plans.lockTerm(require(id).date());
		Closure closure = require(id);
		LocalDate date = closure.date();
		DayPlan before = plans.plan(date, date);
		closures.delete(id);
		times.requireNotStarted(date, closure.firstPeriod() == null ? 1 : closure.firstPeriod());
		DayPlan after = plans.plan(date, date);
		List<Placed> returned = after.lessons().stream().filter(item -> !before.lessons().contains(item)).toList();
		returned.forEach(item -> requireNoClash(after, item));
		tell(Kind.LESSONS_REOPENED, closure, returned);
	}

	/** 하루 전체면 첫 교시부터 본다. */
	private UUID requireTime(Closure.Input input) {
		if ((input.firstPeriod() == null) != (input.lastPeriod() == null)) {
			throw ApiException.invalid("교시를 확인해 주세요.");
		}
		return input.firstPeriod() == null ? times.requireUpcoming(input.date(), 1, 1)
				: times.requireUpcoming(input.date(), input.firstPeriod(), input.lastPeriod());
	}

	/** 삭제한 시간에 그 반이 하기로 한 보강. */
	private static boolean isMakeupIn(Closure closure, Placed lesson) {
		return lesson.makeup()
				&& (closure.firstPeriod() == null || (closure.firstPeriod() < lesson.period() + lesson.length()
						&& closure.lastPeriod() >= lesson.period()))
				&& (closure.wholeSchool() || closure.targets()
					.stream()
					.anyMatch(target -> lesson.classes().stream().anyMatch(target::includes)));
	}

	private static boolean isIn(List<Placed> lessons, Side side) {
		return lessons.stream()
			.anyMatch(item -> item.blockId().equals(side.blockId()) && item.originalDate().equals(side.date()));
	}

	/** 교체를 취소해서 원래 때로 돌아간 수업이 그사이 넣은 수업과 겹치지 않는지 확인한다. */
	private void requireRoomToReturn(Swap swap) {
		for (Side side : List.of(swap.requester(), swap.peer())) {
			DayPlan plan = plans.plan(side.date(), side.date());
			plan.find(side.blockId(), side.date()).ifPresent(item -> requireNoClash(plan, item));
		}
	}

	private static void requireNoClash(DayPlan plan, Placed lesson) {
		plan.clash(lesson).ifPresent(other -> {
			throw ApiException.returnClash(String.join(", ", lesson.classes()), lesson.date(), lesson.period(),
					String.join(", ", other.classes()));
		});
	}

	/** 그 시간에 수업하던 교사와 대상 학급에 알린다. 이유는 담지 않는다. */
	private void tell(Kind kind, Closure closure, List<Placed> lessons) {
		List<UUID> teachers = lessons.stream()
			.flatMap(item -> Stream.concat(item.teachers().stream(), item.originalTeachers().stream()))
			.distinct()
			.toList();
		List<String> classes = closure.targets().stream().map(ClassTarget::label).toList();
		news.write(kind, Audience.teachers(teachers)
			.and(closure.wholeSchool() ? Audience.ALL_STUDENTS : Audience.students(classes)),
				Detail.closure(closure.date(), closure.firstPeriod(), closure.lastPeriod(), classes));
	}

	private Closure require(UUID id) {
		return closures.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

}
