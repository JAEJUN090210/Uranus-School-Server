package com.uranus.school.timetable;

/** 가능한 한 지킬 조건의 중요도. */
public enum Importance {

	LOW(1), MEDIUM(4), HIGH(16);

	public final int weight;

	Importance(int weight) {
		this.weight = weight;
	}

}
