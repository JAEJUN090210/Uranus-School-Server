package com.uranus.school.change;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** 며칠 동안 실제로 하는 모든 수업과, 교사가 수업할 수 없는 시간. 대강과 교체의 충돌을 여기에서 검사한다. */
record DayPlan(List<Placed> lessons, Set<Unavailable> unavailable) {

	/**
	 * 그 날 실제로 하는 수업 하나.
	 *
	 * @param originalDate 주간 시간표대로라면 하는 날. blockId와 함께 수업을 구분한다.
	 * @param moved 교체로 옮긴 수업인지
	 * @param makeup 보강인지. blockId는 보강의 id이다.
	 * @param cut 일부 교시를 삭제해 원래보다 짧은지
	 * @param teachers 대강을 반영한 교사
	 * @param classes 그 시간에 수업을 듣는 학급. 삭제해서 듣지 않는 학급은 빠진다.
	 * @param originalTeachers 원래 담당 교사
	 */
	record Placed(UUID blockId, LocalDate originalDate, boolean moved, boolean makeup, boolean cut,
			LocalDateTime startsAt, int period, int length, UUID termId, List<String> classes, int sections, Set<UUID> rooms, Set<UUID> teachers,
			Set<UUID> originalTeachers) {

		LocalDate date() {
			return startsAt.toLocalDate();
		}

		boolean changed() {
			return moved || !teachers.equals(originalTeachers);
		}

		private boolean sameTime(Placed other) {
			return date().equals(other.date()) && period < other.period + other.length
					&& other.period < period + length;
		}

	}

	record Unavailable(UUID termId, UUID teacherId, int day, int period) {
	}

	/** 두 수업의 자리를 바꿀 수 없는 이유. */
	enum Problem {

		ALREADY_CHANGED("이미 대강이나 교체로 바뀐 수업입니다."),
		PARTLY_CLOSED("일부 교시를 삭제한 수업입니다."),
		REQUEST_IN_PROGRESS("이미 교체를 요청 중인 수업입니다."),
		PEER_WITHOUT_ACCOUNT("상대 교사에게 로그인 계정이 없어 요청할 수 없습니다."),
		REQUESTER_BUSY("옮겨 갈 시간에 요청한 교사의 다른 수업이 있습니다."),
		PEER_BUSY("옮겨 갈 시간에 상대 교사의 다른 수업이 있습니다."),
		REQUESTER_UNAVAILABLE("옮겨 갈 시간이 요청한 교사가 수업할 수 없는 시간입니다."),
		PEER_UNAVAILABLE("옮겨 갈 시간이 상대 교사가 수업할 수 없는 시간입니다."),
		ROOM_BUSY("옮겨 갈 시간에 다른 수업이 교실을 사용합니다.");

		final String message;

		Problem(String message) {
			this.message = message;
		}

	}

	/** 이미 읽은 날은 다시 더하지 않는다. */
	DayPlan with(DayPlan other) {
		return new DayPlan(Stream.concat(lessons.stream(), other.lessons.stream()).distinct().toList(),
				Stream.concat(unavailable.stream(), other.unavailable.stream())
					.collect(Collectors.toSet()));
	}

	/** 주간 시간표에 있는 수업을 찾는다. 보강은 찾지 않는다. */
	Optional<Placed> find(UUID blockId, LocalDate originalDate) {
		return lessons.stream()
			.filter(item -> !item.makeup() && item.blockId().equals(blockId) && item.originalDate().equals(originalDate))
			.findFirst();
	}

	Optional<Placed> makeup(UUID id) {
		return lessons.stream().filter(item -> item.makeup() && item.blockId().equals(id)).findFirst();
	}

	/** 그 자리와 같은 시간에 교사가 하는 수업. */
	Optional<Placed> lessonOf(UUID teacherId, Placed at) {
		return others(at, Set.of()).filter(item -> item.teachers().contains(teacherId)).findFirst();
	}

	boolean isUnavailable(UUID teacherId, Placed at) {
		return Stream.iterate(at.period(), period -> period + 1)
			.limit(at.length())
			.anyMatch(period -> unavailable
				.contains(new Unavailable(at.termId(), teacherId, at.date().getDayOfWeek().getValue(), period)));
	}

	/** 두 수업이 자리를 바꾸면 다른 수업과 겹치는지. mine은 요청한 교사의 수업이다. */
	Optional<Problem> collision(Placed mine, Placed peers) {
		if (isTaken(mine.teachers(), Placed::teachers, mine, peers)) {
			return Optional.of(Problem.REQUESTER_BUSY);
		}
		if (isTaken(peers.teachers(), Placed::teachers, peers, mine)) {
			return Optional.of(Problem.PEER_BUSY);
		}
		if (isTaken(mine.rooms(), Placed::rooms, mine, peers) || isTaken(peers.rooms(), Placed::rooms, peers, mine)) {
			return Optional.of(Problem.ROOM_BUSY);
		}
		return Optional.empty();
	}

	/** 겹치는 수업과 수업할 수 없는 시간을 모두 확인한다. */
	Optional<Problem> swapProblem(Placed mine, Placed peers) {
		if (mine.changed() || peers.changed()) {
			return Optional.of(Problem.ALREADY_CHANGED);
		}
		if (mine.cut() || peers.cut()) {
			return Optional.of(Problem.PARTLY_CLOSED);
		}
		return collision(mine, peers).or(() -> {
			if (mine.teachers().stream().anyMatch(teacher -> isUnavailable(teacher, peers))) {
				return Optional.of(Problem.REQUESTER_UNAVAILABLE);
			}
			if (peers.teachers().stream().anyMatch(teacher -> isUnavailable(teacher, mine))) {
				return Optional.of(Problem.PEER_UNAVAILABLE);
			}
			return Optional.empty();
		});
	}

	/** 같은 시간에 학급, 교사, 교실이 겹치는 다른 수업. */
	Optional<Placed> clash(Placed lesson) {
		return others(lesson)
			.filter(item -> !Collections.disjoint(lesson.classes(), item.classes())
					|| !Collections.disjoint(lesson.teachers(), item.teachers())
					|| !Collections.disjoint(lesson.rooms(), item.rooms()))
			.findFirst();
	}

	/** moving이 to의 자리로 갈 때 필요한 교사나 교실을 다른 수업이 쓰고 있는지. */
	private boolean isTaken(Set<UUID> needed, Function<Placed, Set<UUID>> used, Placed moving,
			Placed to) {
		return others(to, Set.of(moving, to)).anyMatch(item -> !Collections.disjoint(needed, used.apply(item)));
	}

	/** 같은 시간의 다른 수업. */
	Stream<Placed> others(Placed lesson) {
		return others(lesson, Set.of(lesson));
	}

	private Stream<Placed> others(Placed at, Collection<Placed> except) {
		return lessons.stream().filter(at::sameTime).filter(Predicate.not(except::contains));
	}

}
