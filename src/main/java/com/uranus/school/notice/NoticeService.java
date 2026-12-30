package com.uranus.school.notice;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.uranus.school.account.Role;
import com.uranus.school.auth.CurrentAccount;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.masterdata.SchoolClass;
import com.uranus.school.masterdata.TermRepository;
import com.uranus.school.news.News.Audience;
import com.uranus.school.news.News.Detail;
import com.uranus.school.news.News.Kind;
import com.uranus.school.news.NewsWriter;
import com.uranus.school.notice.Notice.Target;
import com.uranus.school.school.SchoolSettings.TeacherNameVisibility;
import com.uranus.school.viewing.TeacherNames;

import org.springframework.stereotype.Service;

/** 이번 학기의 공지사항. 방학에는 다가올 학기에 쓴다. 학교 범위에서 호출해야 한다. */
@Service
class NoticeService {

	static final int MAX_PINNED = 3;

	private static final Clock CLOCK = Clock.system(ZoneId.of("Asia/Seoul"));

	private final NoticeRepository notices;

	private final TermRepository terms;

	private final NewsWriter news;

	NoticeService(NoticeRepository notices, TermRepository terms, NewsWriter news) {
		this.notices = notices;
		this.terms = terms;
		this.news = news;
	}

	private Optional<UUID> currentTerm() {
		return terms.nearest(LocalDate.now(CLOCK));
	}

	List<Notice> list(CurrentAccount reader) {
		return currentTerm().map(term -> notices.list(term, reader.id())).orElse(List.of());
	}

	/** 이름을 숨기는 학교에서는 작성자를 보내지 않는다. */
	List<Notice> listFor(int grade, int number, TeacherNameVisibility visibility) {
		UUID term = currentTerm().orElseThrow(NoticeService::notFound);
		if (terms.classes(term).stream().noneMatch(item -> item.grade() == grade && item.number() == number)) {
			throw notFound();
		}
		return notices.listFor(term, grade, number)
			.stream()
			.map(notice -> notice.withAuthor(TeacherNames.forStudents(List.of(notice.author()), visibility)
				.stream()
				.findFirst()
				.orElse(null)))
			.toList();
	}

	Notice write(CurrentAccount author, Notice.Input input) {
		UUID term = currentTerm().orElseThrow(() -> new ApiException(ErrorCode.NO_TERM));
		List<Target> targets = targets(author, term, input);
		Notice notice = require(notices.insert(term, author.id(), input.title().strip(), input.body().strip(),
				input.wholeSchool(), targets), author);
		// 새 공지는 학생에게만 알린다.
		news.write(Kind.NOTICE_POSTED,
				input.wholeSchool() ? Audience.ALL_STUDENTS
						: Audience.students(targets.stream()
							.map(target -> target.grade() + (target.number() == null ? "" : "-" + target.number()))
							.toList()),
				Detail.notice(notice.id(), notice.title()));
		return notice;
	}

	/** 쓴 사람만 고칠 수 있다. */
	Notice edit(CurrentAccount author, UUID id, Notice.Input input) {
		var key = lock(id);
		if (!key.authorId().equals(author.id())) {
			throw new ApiException(ErrorCode.FORBIDDEN);
		}
		List<Target> targets = targets(author, key.termId(), input);
		notices.update(id, input.title().strip(), input.body().strip(), input.wholeSchool(), targets);
		return require(id, author);
	}

	/** 쓴 사람과 학교 관리자가 지울 수 있다. */
	void delete(CurrentAccount account, UUID id) {
		if (!lock(id).authorId().equals(account.id()) && account.role() != Role.SCHOOL_ADMIN) {
			throw new ApiException(ErrorCode.FORBIDDEN);
		}
		notices.delete(id);
		news.forgetNotice(id);
	}

	Notice pin(CurrentAccount admin, UUID id, boolean pinned) {
		var key = lock(id);
		if (pinned && !key.pinned() && notices.countPinned(key.termId()) >= MAX_PINNED) {
			throw new ApiException(ErrorCode.PIN_LIMIT);
		}
		notices.pin(id, pinned);
		return require(id, admin);
	}

	/** 학교 전체는 관리자만 고를 수 있다. 학년 전체를 고르면 그 학년의 반은 따로 저장하지 않는다. */
	private List<Target> targets(CurrentAccount author, UUID term, Notice.Input input) {
		if (input.wholeSchool()) {
			if (author.role() != Role.SCHOOL_ADMIN) {
				throw new ApiException(ErrorCode.FORBIDDEN);
			}
			return List.of();
		}
		if (input.targets().isEmpty()) {
			throw ApiException.invalid("공지를 볼 학년이나 반을 골라 주세요.");
		}
		List<SchoolClass> classes = terms.classes(term);
		for (Target target : input.targets()) {
			if (classes.stream()
				.noneMatch(item -> item.grade() == target.grade()
						&& (target.number() == null || item.number() == target.number()))) {
				throw ApiException.invalid("이번 학기에 없는 학년이나 반입니다.");
			}
		}
		return input.targets()
			.stream()
			.distinct()
			.filter(target -> target.number() == null || !input.targets().contains(new Target(target.grade(), null)))
			.toList();
	}

	/** 고정한 수를 세는 동안 다른 공지가 고정되지 않게 학기를 잠근다. */
	private NoticeRepository.Key lock(UUID id) {
		terms.findForUpdate(notices.key(id).orElseThrow(NoticeService::notFound).termId());
		return notices.key(id).orElseThrow(NoticeService::notFound);
	}

	private Notice require(UUID id, CurrentAccount reader) {
		return notices.find(id, reader.id()).orElseThrow(NoticeService::notFound);
	}

	private static ApiException notFound() {
		return new ApiException(ErrorCode.NOT_FOUND);
	}

}
