package com.uranus.school.excel;

import java.util.ArrayList;
import java.util.List;

import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;

/** 엑셀 파일의 오류를 모아 한 번에 알려준다. */
public final class ExcelErrors {

	private static final int LIMIT = 200;

	/** row는 엑셀에 보이는 행 번호이며, 시트 전체의 문제이면 null이다. */
	public record Error(String sheet, Integer row, String column, String message) {
	}

	private final List<Error> errors = new ArrayList<>();

	public void add(ExcelRow row, String column, String message) {
		add(new Error(row.sheet(), row.number(), column, message));
	}

	void add(Error error) {
		if (errors.size() < LIMIT) {
			errors.add(error);
		}
	}

	public void throwIfAny() {
		if (!errors.isEmpty()) {
			throw ApiException.withIssues(ErrorCode.EXCEL_INVALID, errors);
		}
	}

}
