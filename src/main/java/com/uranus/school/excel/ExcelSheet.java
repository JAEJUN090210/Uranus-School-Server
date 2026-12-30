package com.uranus.school.excel;

import java.util.Arrays;
import java.util.List;

/** 양식을 만들 때와 읽을 때 함께 쓰는 시트의 정의. */
public record ExcelSheet(String name, List<Column> columns) {

	/** width는 글자 수 기준이다. */
	public record Column(String header, boolean required, int width) {
	}

	public static ExcelSheet of(String name, Column... columns) {
		return new ExcelSheet(name, Arrays.asList(columns));
	}

	public static Column required(String header, int width) {
		return new Column(header, true, width);
	}

	public static Column optional(String header, int width) {
		return new Column(header, false, width);
	}

	List<String> headers() {
		return columns.stream().map(Column::header).toList();
	}

}
