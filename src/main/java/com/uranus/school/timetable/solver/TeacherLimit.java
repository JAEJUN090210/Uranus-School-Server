package com.uranus.school.timetable.solver;

import java.util.List;

/** 같은 교사는 항상 같은 객체를 쓴다. */
final class TeacherLimit {

	private final int maxDaily;

	private final int maxConsecutive;

	TeacherLimit(int maxDaily, int maxConsecutive) {
		this.maxDaily = maxDaily;
		this.maxConsecutive = maxConsecutive;
	}

	/** 하루 수업 수와 연속 수업 수가 제한을 넘은 만큼의 합. */
	long excess(List<Block> blocksInDay) {
		int occupied = 0;
		int total = 0;
		for (Block block : blocksInDay) {
			occupied |= ((1 << block.length()) - 1) << block.getPeriod();
			total += block.length();
		}
		int longest = 0;
		for (int run = occupied; run != 0; run &= run << 1) {
			longest++;
		}
		return Math.max(0, total - maxDaily) + Math.max(0, longest - maxConsecutive);
	}

}
