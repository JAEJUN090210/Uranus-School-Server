package com.uranus.school.viewing;

import java.util.List;

import com.uranus.school.school.SchoolSettings.TeacherNameVisibility;

/** 학생에게 보여줄 교사 이름. 가리거나 숨긴 이름의 원문은 응답에 담지 않는다. */
public final class TeacherNames {

	private TeacherNames() {
	}

	public static List<String> forStudents(List<String> names, TeacherNameVisibility visibility) {
		return switch (visibility) {
			case FULL -> names;
			case MASKED -> names.stream().map(TeacherNames::mask).toList();
			case HIDDEN -> List.of();
		};
	}

	/** 첫 글자와 끝 글자만 남긴다. 두 글자면 첫 글자만 남긴다. 예: 이서연 → 이*연, 이산 → 이* */
	static String mask(String name) {
		int[] letters = name.codePoints().toArray();
		StringBuilder masked = new StringBuilder();
		for (int i = 0; i < letters.length; i++) {
			boolean shown = letters.length > 1 && (i == 0 || (i == letters.length - 1 && letters.length > 2));
			masked.appendCodePoint(shown ? letters[i] : '*');
		}
		return masked.toString();
	}

}
