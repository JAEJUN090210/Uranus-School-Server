package com.uranus.school.viewing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.uranus.school.school.SchoolSettings.TeacherNameVisibility;

import org.junit.jupiter.api.Test;

class TeacherNamesTests {

	@Test
	void masksTheMiddleOfNames() {
		assertThat(List.of("이서연", "이산", "남궁민수", "이").stream().map(TeacherNames::mask))
			.containsExactly("이*연", "이*", "남**수", "*");
	}

	@Test
	void followsTheSchoolSetting() {
		List<String> names = List.of("이서연", "김민수");

		assertThat(TeacherNames.forStudents(names, TeacherNameVisibility.FULL)).isEqualTo(names);
		assertThat(TeacherNames.forStudents(names, TeacherNameVisibility.MASKED)).containsExactly("이*연", "김*수");
		assertThat(TeacherNames.forStudents(names, TeacherNameVisibility.HIDDEN)).isEmpty();
	}

}
