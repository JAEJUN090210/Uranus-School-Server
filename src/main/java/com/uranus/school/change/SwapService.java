package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.uranus.school.change.DayPlan.Placed;
import com.uranus.school.change.DayPlan.Problem;
import com.uranus.school.change.Swap.Status;
import com.uranus.school.change.SwapRepository.Label;
import com.uranus.school.change.SwapRepository.Occurrence;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.news.News.Audience;
import com.uranus.school.news.News.Detail;
import com.uranus.school.news.News.Kind;
import com.uranus.school.news.News.Lesson;
import com.uranus.school.news.NewsWriter;
import com.uranus.school.school.SchoolRepository;
import com.uranus.school.school.SchoolSettings.SwapApproval;

import org.springframework.stereotype.Service;

/** 교사끼리 수업을 교체한다. 학교 범위에서 호출해야 한다. */
@Service
class SwapService {

	/** 오늘부터 이만큼 안의 수업만 교체할 수 있다. */
	private static final int WEEKS = 4;

	private static final Audience NOBODY_ELSE = Audience.teachers(List.of());

	private static final String CHANGED_MEANWHILE = "그사이 시간표가 바뀌어 반영하지 못했습니다. ";

	private final SwapRepository swaps;

	private final DayPlanRepository plans;

	private final SchoolRepository schools;

	private final NewsWriter news;

	SwapService(SwapRepository swaps, DayPlanRepository plans, SchoolRepository schools, NewsWriter news) {
		this.swaps = swaps;
		this.plans = plans;
		this.schools = schools;
		this.news = news;
	}

	/** 같은 학급에서 길이가 같은 다른 교사의 수업. 바꿀 수 없는 수업은 이유를 함께 알려준다. */
	List<Swap.Option> options(UUID accountId, UUID blockId, LocalDate date) {
		UUID requester = requireTeacher(accountId);
		LocalDate today = ChangeClock.today();
		DayPlan plan = plans.plan(today, today.plusWeeks(WEEKS)).with(plans.dayOf(blockId, date));
		Placed mine = plan.find(blockId, date).orElseThrow(SwapService::notFound);
		requireSwappable(requester, mine);
		List<Placed> candidates = plan.lessons()
			.stream()
			.filter(item -> isPair(mine, item) && ChangeClock.isUpcoming(item))
			.toList();
		Map<UUID, Label> labels = swaps.labels(candidates.stream().map(Placed::blockId).distinct().toList());
		Set<Occurrence> pending = swaps.pending();
		Set<UUID> withAccount = swaps.teachersWithAccount();
		return candidates.stream().map(item -> {
			Problem problem = problem(plan, mine, item, pending, withAccount).orElse(null);
			Label label = labels.get(item.blockId());
			return new Swap.Option(item.blockId(), item.date(), item.period(), item.length(), label.lesson(),
					label.teacher(), problem == null ? null : problem.name(), problem == null ? null : problem.message);
		}).toList();
	}

	Swap request(UUID accountId, Swap.Input input) {
		UUID requester = requireTeacher(accountId);
		plans.lockTerm(input.date());
		DayPlan plan = plans.dayOf(input.blockId(), input.date()).with(plans.dayOf(input.peerBlockId(), input.peerDate()));
		Placed mine = plan.find(input.blockId(), input.date()).orElseThrow(SwapService::notFound);
		Placed peers = plan.find(input.peerBlockId(), input.peerDate()).orElseThrow(SwapService::notFound);
		requireSwappable(requester, mine);
		if (!isPair(mine, peers)) {
			throw ApiException.invalid("같은 학급에서 길이가 같은 다른 교사의 수업과만 교체할 수 있습니다. 이동수업은 교체할 수 없습니다.");
		}
		ChangeClock.requireUpcoming(peers);
		if (peers.date().isAfter(ChangeClock.today().plusWeeks(WEEKS))) {
			throw tooFar();
		}
		problem(plan, mine, peers, swaps.pending(), swaps.teachersWithAccount()).ifPresent(problem -> {
			throw notSwappable(problem);
		});
		Placed first = mine.startsAt().isBefore(peers.startsAt()) ? mine : peers;
		Swap swap = require(
				swaps.insert(requester, peers.originalTeachers().iterator().next(), input, ChangeClock.startOf(first)));
		return tell(Kind.SWAP_REQUESTED, toPeer(swap), swap);
	}

	/** 학교 설정이 상대 교사만 승인하는 방식이면 바로 반영한다. */
	Swap accept(UUID schoolId, UUID accountId, UUID id) {
		Swap swap = lock(id, requireTeacher(accountId), false);
		requireStatus(swap, Status.PEER_PENDING);
		if (schools.settings(schoolId).swapApproval() == SwapApproval.PEER_AND_ADMIN) {
			swaps.update(id, Status.ADMIN_PENDING, null);
			return tell(Kind.SWAP_ACCEPTED, Audience.ADMINS, require(id));
		}
		return apply(swap, Audience.ADMINS);
	}

	Swap reject(UUID accountId, UUID id, String note) {
		Swap swap = lock(id, requireTeacher(accountId), false);
		requireStatus(swap, Status.PEER_PENDING);
		return tell(Kind.SWAP_REJECTED, toRequester(swap), close(id, Status.REJECTED, note));
	}

	/** 요청한 교사는 반영하기 전까지 취소할 수 있다. */
	Swap withdraw(UUID accountId, UUID id) {
		Swap swap = lock(id, requireTeacher(accountId), true);
		requireStatus(swap, Status.PEER_PENDING, Status.ADMIN_PENDING);
		return close(id, Status.CANCELLED, null);
	}

	Swap approve(UUID id) {
		Swap swap = lock(id);
		requireStatus(swap, Status.ADMIN_PENDING);
		return apply(swap, NOBODY_ELSE);
	}

	Swap giveBack(UUID id, String note) {
		Swap swap = lock(id);
		requireStatus(swap, Status.ADMIN_PENDING);
		return tell(Kind.SWAP_RETURNED, toBoth(swap), close(id, Status.RETURNED, note));
	}

	/** 반영한 교체를 되돌린다. 두 수업 중 하나라도 시작했으면 되돌릴 수 없다. */
	Swap undo(UUID id, String note) {
		Swap swap = lock(id);
		requireStatus(swap, Status.APPLIED);
		DayPlan plan = planOf(swap);
		Placed mine = plan.find(swap.requester().blockId(), swap.requester().date()).orElseThrow(SwapService::notFound);
		Placed peers = plan.find(swap.peer().blockId(), swap.peer().date()).orElseThrow(SwapService::notFound);
		ChangeClock.requireUpcoming(mine);
		ChangeClock.requireUpcoming(peers);
		// 지금은 서로의 자리에 있으므로 다시 맞바꾸면 원래대로 돌아간다.
		plan.collision(mine, peers).ifPresent(problem -> {
			throw notSwappable(problem);
		});
		return tell(Kind.SWAP_UNDONE, toBoth(swap).and(toClass(swap)), close(id, Status.CANCELLED, note));
	}

	/** 다른 일 때문에 취소된 요청이나 교체를 알린다. swap은 취소하기 전의 것이다. */
	void tellCancelled(Swap swap) {
		boolean applied = swap.status() == Status.APPLIED;
		tell(applied ? Kind.SWAP_UNDONE : Kind.SWAP_FAILED, applied ? toBoth(swap).and(toClass(swap)) : toBoth(swap), swap);
	}

	List<Swap> list(LocalDate from) {
		return swaps.list(fromOrRecent(from));
	}

	/** 수업을 맡지 않은 관리자는 자신의 교체가 없다. */
	List<Swap> listOf(UUID accountId, LocalDate from) {
		return swaps.teacherOf(accountId).map(teacher -> swaps.listOf(teacher, fromOrRecent(from))).orElse(List.of());
	}

	private static LocalDate fromOrRecent(LocalDate from) {
		return from != null ? from : ChangeClock.today().minusWeeks(WEEKS);
	}

	/**
	 * 요청한 뒤에 시간표가 바뀌어 겹치면 반영하지 않고 취소한다. 취소한 이유는 note에 남는다.
	 *
	 * @param others 두 교사와 그 반 말고도 반영한 것을 알릴 사람
	 */
	private Swap apply(Swap swap, Audience others) {
		DayPlan plan = planOf(swap);
		Optional<Placed> mine = plan.find(swap.requester().blockId(), swap.requester().date());
		Optional<Placed> peers = plan.find(swap.peer().blockId(), swap.peer().date());
		Problem problem = mine.isEmpty() || peers.isEmpty() ? Problem.ALREADY_CHANGED
				: plan.swapProblem(mine.get(), peers.get()).orElse(null);
		if (problem != null) {
			return tell(Kind.SWAP_FAILED, toBoth(swap),
					close(swap.id(), Status.CANCELLED, CHANGED_MEANWHILE + problem.message));
		}
		return tell(Kind.SWAP_APPLIED, toBoth(swap).and(toClass(swap)).and(others),
				close(swap.id(), Status.APPLIED, null));
	}

	private Swap tell(Kind kind, Audience audience, Swap swap) {
		news.write(kind, audience, Detail.swap(lesson(swap.requester()), lesson(swap.peer())));
		return swap;
	}

	private static Lesson lesson(Swap.Side side) {
		return new Lesson(side.date(), side.period(), side.length(), side.classes(), side.lesson(), side.teacher());
	}

	private static Audience toRequester(Swap swap) {
		return Audience.teachers(List.of(swap.requester().teacher().id()));
	}

	private static Audience toPeer(Swap swap) {
		return Audience.teachers(List.of(swap.peer().teacher().id()));
	}

	private static Audience toBoth(Swap swap) {
		return toRequester(swap).and(toPeer(swap));
	}

	private static Audience toClass(Swap swap) {
		return Audience.students(swap.requester().classes());
	}

	private DayPlan planOf(Swap swap) {
		return plans.dayOf(swap.requester().blockId(), swap.requester().date())
			.with(plans.dayOf(swap.peer().blockId(), swap.peer().date()));
	}

	private static Optional<Problem> problem(DayPlan plan, Placed mine, Placed peers, Set<Occurrence> pending,
			Set<UUID> withAccount) {
		if (pending.contains(occurrence(mine)) || pending.contains(occurrence(peers))) {
			return Optional.of(Problem.REQUEST_IN_PROGRESS);
		}
		if (!withAccount.containsAll(peers.originalTeachers())) {
			return Optional.of(Problem.PEER_WITHOUT_ACCOUNT);
		}
		return plan.swapProblem(mine, peers);
	}

	private static Occurrence occurrence(Placed lesson) {
		return new Occurrence(lesson.blockId(), lesson.originalDate());
	}

	private static void requireSwappable(UUID requester, Placed mine) {
		if (!mine.originalTeachers().contains(requester)) {
			throw ApiException.invalid("자신의 수업만 교체를 요청할 수 있습니다.");
		}
		if (!isSingle(mine)) {
			throw ApiException.invalid("이동수업과 교사가 여러 명인 수업은 교체할 수 없습니다.");
		}
		ChangeClock.requireUpcoming(mine);
		if (mine.date().isAfter(ChangeClock.today().plusWeeks(WEEKS))) {
			throw tooFar();
		}
	}

	private static boolean isSingle(Placed lesson) {
		return lesson.classes().size() == 1 && lesson.sections() == 1 && lesson.originalTeachers().size() == 1;
	}

	private static boolean isPair(Placed mine, Placed other) {
		return !other.makeup() && isSingle(other) && other.termId().equals(mine.termId()) && other.classes().equals(mine.classes())
				&& other.length() == mine.length() && !other.originalTeachers().equals(mine.originalTeachers());
	}

	/** 요청한 교사나 상대 교사로서 잠근다. 다른 사람에게는 없는 요청으로 보인다. */
	private Swap lock(UUID id, UUID teacherId, boolean asRequester) {
		Swap swap = lock(id);
		if (!(asRequester ? swap.requester() : swap.peer()).teacher().id().equals(teacherId)) {
			throw notFound();
		}
		return swap;
	}

	private Swap lock(UUID id) {
		plans.lockTerm(require(id).requester().date());
		return require(id);
	}

	private static void requireStatus(Swap swap, Status... allowed) {
		if (!Set.of(allowed).contains(swap.status())) {
			throw new ApiException(ErrorCode.SWAP_CLOSED);
		}
	}

	private Swap close(UUID id, Status status, String note) {
		swaps.update(id, status, note == null || note.isBlank() ? null : note.strip());
		return require(id);
	}

	private Swap require(UUID id) {
		return swaps.find(id).orElseThrow(SwapService::notFound);
	}

	private UUID requireTeacher(UUID accountId) {
		return swaps.teacherOf(accountId).orElseThrow(() -> new ApiException(ErrorCode.FORBIDDEN));
	}

	private static ApiException tooFar() {
		return ApiException.invalid("오늘부터 " + WEEKS + "주 안의 수업만 교체할 수 있습니다.");
	}

	private static ApiException notSwappable(Problem problem) {
		return ApiException.notSwappable(problem.name(), problem.message);
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND);
	}

}
