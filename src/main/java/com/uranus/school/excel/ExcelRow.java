package com.uranus.school.excel;

import java.util.Map;

/** 머리글로 값을 찾는 한 행. 값은 앞뒤 공백을 뺀 문자열이고, 빈 칸은 빈 문자열이다. */
public record ExcelRow(String sheet, int number, Map<String, String> values) {

	public String get(String column) {
		return values.getOrDefault(column, "");
	}

	/** 비어 있으면 오류를 기록하고 null을 반환한다. */
	public String require(String column, ExcelErrors errors) {
		String value = get(column);
		if (value.isEmpty()) {
			errors.add(this, column, "값을 입력해 주세요.");
			return null;
		}
		return value;
	}

	/** 비어 있거나 범위를 벗어나면 오류를 기록하고 null을 반환한다. */
	public Integer requireInt(String column, int min, int max, ExcelErrors errors) {
		return require(column, errors) == null ? null : optionalInt(column, min, max, errors);
	}

	public Integer optionalInt(String column, int min, int max, ExcelErrors errors) {
		String value = get(column);
		if (value.isEmpty()) {
			return null;
		}
		if (value.matches("\\d{1,4}")) {
			int number = Integer.parseInt(value);
			if (number >= min && number <= max) {
				return number;
			}
		}
		errors.add(this, column, min + "~" + max + " 사이의 숫자를 입력해 주세요.");
		return null;
	}

}
