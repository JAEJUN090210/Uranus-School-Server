package com.uranus.school.viewing;

import java.util.UUID;

/** 누구의 시간표를 볼지. 학급은 학기마다 새로 만들어지므로 id 대신 학년과 반으로 찾는다. */
sealed interface Target {

	record OfClass(int grade, int number) implements Target {
	}

	record OfTeacher(UUID id) implements Target {
	}

	record OfRoom(UUID id) implements Target {
	}

}
