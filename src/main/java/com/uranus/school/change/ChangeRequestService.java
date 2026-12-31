package com.uranus.school.change;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import com.uranus.school.change.ChangeRequest.Kind;
import com.uranus.school.change.DayPlan.Placed;
import com.uranus.school.change.Swap.Status;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.common.Person;
import com.uranus.school.news.News;
import com.uranus.school.news.News.Audience;
import com.uranus.school.news.News.Detail;
import com.uranus.school.news.News.Lesson;
import com.uranus.school.news.NewsWriter;

import org.springframework.stereotype.Service;

/** 교사가 대강과 보강을 신청하고 관리자가 승인한다. 학교 범위에서 호출해야 한다. */
@Service
class ChangeRequestService {

	/** 기간을 정하지 않으면 이만큼 지난 것부터 본다. */
	private static final int WEEKS = 4;

	private final ChangeRequestRepository requests;

	private final SubstitutionService substitutions;

	private final MakeupService makeups;

	private final SwapRepository teachers;

	private final DayPlanRepository plans;

	private final NewsWriter news;

	ChangeRequestService(ChangeRequestRepository requests, SubstitutionService substitutions, MakeupService makeups,
			SwapRepository teachers, DayPlanRepository plans, NewsWriter news) {
		this.requests = requests;
		this.substitutions = substitutions;
		this.makeups = makeups;
		this.teachers = teachers;
		this.plans = plans;
		this.news = news;
	}

	/** 자신의 수업을 대신할 교사를 정해 신청한다. */
	ChangeRequest request(UUID accountId, ChangeRequest.SubstitutionInput input) {
		UUID requester = requireTeacher(accountId);
		Placed lesson = substitutions.check(
				new Substitution.Input(input.blockId(), input.date(), requester, input.substituteId(), input.reason()));
		if (!teachers.teachersWithAccount().contains(input.substituteId())) {
			throw new ApiException(ErrorCode.NO_ACCOUNT);
		}
		if (requests.isSubstitutionPending(requester, input.blockId(), input.date())) {
			throw new ApiException(ErrorCode.REQUEST_IN_PROGRESS);
		}
		ChangeRequest request = require(requests.insert(requester, input, ChangeClock.startOf(lesson)));
		return tell(News.Kind.SUBSTITUTION_REQUESTED, to(request.substitute()), request);
	}

	/** 자신이 할 보강을 신청한다. */
	ChangeRequest request(UUID accountId, ChangeRequest.MakeupInput input) {
		Makeup.Input makeup = input.by(requireTeacher(accountId));
		MakeupService.Checked checked = makeups.check(makeup);
		if (requests.isMakeupPending(makeup)) {
			throw new ApiException(ErrorCode.REQUEST_IN_PROGRESS);
		}
		ChangeRequest request = require(
				requests.insert(makeup, checked.classId(), ChangeClock.startOf(checked.lesson())));
		return tell(News.Kind.MAKEUP_REQUESTED, Audience.ADMINS, request);
	}

	/** 대신할 교사가 수락하면 관리자의 승인을 기다린다. */
	ChangeRequest accept(UUID accountId, UUID id) {
		requireSubstitute(lock(id), accountId);
		return tell(News.Kind.SUBSTITUTION_ACCEPTED, Audience.ADMINS, close(id, Status.ADMIN_PENDING, null));
	}

	ChangeRequest reject(UUID accountId, UUID id, String note) {
		requireSubstitute(lock(id), accountId);
		ChangeRequest rejected = close(id, Status.REJECTED, note);
		return tell(News.Kind.SUBSTITUTION_REJECTED, to(rejected.requester()), rejected);
	}

	/** 신청한 교사는 승인하기 전까지 취소할 수 있다. */
	ChangeRequest withdraw(UUID accountId, UUID id) {
		ChangeRequest request = lock(id);
		if (!request.requester().id().equals(requireTeacher(accountId))) {
			throw notFound();
		}
		requireStatus(request, Status.PEER_PENDING, Status.ADMIN_PENDING);
		return close(id, Status.CANCELLED, null);
	}

	/** 신청한 뒤에 시간표가 바뀌어 할 수 없으면 반영하지 않고 취소한다. 취소한 이유는 note에 남는다. */
	ChangeRequest approve(UUID id) {
		ChangeRequest request = lock(id);
		requireStatus(request, Status.ADMIN_PENDING);
		try {
			requests.apply(id, request.kind(), switch (request.kind()) {
				case SUBSTITUTION -> substitutions.assign(requests.substitution(id)).id();
				case MAKEUP -> makeups.add(requests.makeup(id)).id();
			});
			return require(id);
		}
		catch (ApiException ex) {
			String reason = ex.code() == ErrorCode.NOT_FOUND ? "그 수업이나 교사가 없어졌습니다." : ex.getMessage();
			ChangeRequest failed = close(id, Status.CANCELLED, "그사이 시간표가 바뀌어 반영하지 못했습니다. " + reason);
			return tell(request.kind() == Kind.MAKEUP ? News.Kind.MAKEUP_FAILED : News.Kind.SUBSTITUTION_FAILED,
					to(failed.requester(), failed.substitute()), failed);
		}
	}

	ChangeRequest giveBack(UUID id, String note) {
		requireStatus(lock(id), Status.ADMIN_PENDING);
		ChangeRequest returned = close(id, Status.RETURNED, note);
		return tell(returned.kind() == Kind.MAKEUP ? News.Kind.MAKEUP_RETURNED : News.Kind.SUBSTITUTION_RETURNED,
				to(returned.requester(), returned.substitute()), returned);
	}

	List<ChangeRequest> list(LocalDate from) {
		return requests.list(fromOrRecent(from));
	}

	/** 자신이 신청했거나 자신이 대신할 것. 수업을 맡지 않은 관리자는 없다. */
	List<ChangeRequest> listOf(UUID accountId, LocalDate from) {
		return teachers.teacherOf(accountId)
			.map(teacher -> requests.listOf(teacher, fromOrRecent(from)))
			.orElse(List.of());
	}

	private static LocalDate fromOrRecent(LocalDate from) {
		return from != null ? from : ChangeClock.today().minusWeeks(WEEKS);
	}

	/** 수업과 관련된 교사에게만 보내고 사유는 담지 않는다. */
	private ChangeRequest tell(News.Kind kind, Audience audience, ChangeRequest request) {
		Lesson lesson = new Lesson(request.date(), request.period(), request.length(), request.classes(), request.lesson(),
				request.requester());
		news.write(kind, audience, request.kind() == Kind.MAKEUP ? Detail.makeup(lesson)
				: Detail.substitution(lesson, request.substitute(), null));
		return request;
	}

	private static Audience to(Person... people) {
		return Audience.teachers(Stream.of(people).filter(Objects::nonNull).map(Person::id).toList());
	}

	private ChangeRequest lock(UUID id) {
		plans.lockTerm(requests.dateOf(id).orElseThrow(ChangeRequestService::notFound));
		return require(id);
	}

	/** 다른 사람에게는 없는 신청으로 보인다. */
	private void requireSubstitute(ChangeRequest request, UUID accountId) {
		if (request.substitute() == null || !request.substitute().id().equals(requireTeacher(accountId))) {
			throw notFound();
		}
		requireStatus(request, Status.PEER_PENDING);
	}

	private static void requireStatus(ChangeRequest request, Status... allowed) {
		if (!List.of(allowed).contains(request.status())) {
			throw new ApiException(ErrorCode.REQUEST_CLOSED);
		}
	}

	private ChangeRequest close(UUID id, Status status, String note) {
		requests.update(id, status, note == null || note.isBlank() ? null : note.strip());
		return require(id);
	}

	private ChangeRequest require(UUID id) {
		return requests.find(id).orElseThrow(ChangeRequestService::notFound);
	}

	private UUID requireTeacher(UUID accountId) {
		return teachers.teacherOf(accountId).orElseThrow(() -> new ApiException(ErrorCode.FORBIDDEN));
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND);
	}

}
