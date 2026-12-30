package com.uranus.school.masterdata;

import static com.uranus.school.excel.ExcelSheet.optional;
import static com.uranus.school.excel.ExcelSheet.required;

import java.util.List;

import com.uranus.school.excel.ExcelSheet;

/** 기초 자료 양식의 시트와 머리글. */
final class MasterDataSheets {

	static final String NAME = "이름";

	static final String LABEL = "구분";

	static final String SUBJECTS = "담당 과목";

	static final String MAX_DAILY = "하루 최대 수업";

	static final String MAX_CONSECUTIVE = "최대 연속 수업";

	static final String UNAVAILABLE = "수업 불가 시간";

	static final String SUBJECT = "과목";

	static final String SHORT_NAME = "약칭";

	static final String ROOM = "교실";

	static final String TYPE = "유형";

	static final String GRADE = "학년";

	static final String NUMBER = "반";

	static final String HOME_ROOM = "학급 교실";

	static final String GROUP = "묶음 이름";

	static final String CLASS = "학급";

	static final String TEACHER = "교사";

	static final String HOURS = "주당 시수";

	static final String BLOCKS = "연속 수업";

	static final String FIXED = "고정 시간";

	static final ExcelSheet TEACHERS = ExcelSheet.of("교사", required(NAME, 14), optional(LABEL, 12),
			optional(SUBJECTS, 24), optional(MAX_DAILY, 16), optional(MAX_CONSECUTIVE, 16), optional(UNAVAILABLE, 28));

	static final ExcelSheet SUBJECT_LIST = ExcelSheet.of("과목", required(SUBJECT, 24), optional(SHORT_NAME, 14));

	static final ExcelSheet ROOMS = ExcelSheet.of("교실", required(ROOM, 24), optional(TYPE, 18));

	static final ExcelSheet CLASSES = ExcelSheet.of("학급", required(GRADE, 8), required(NUMBER, 8),
			optional(HOME_ROOM, 24));

	static final ExcelSheet LESSONS = ExcelSheet.of("수업", required(CLASS, 10), required(SUBJECT, 20),
			required(TEACHER, 28), required(HOURS, 12), optional(BLOCKS, 14), optional(ROOM, 20), optional(FIXED, 20));

	static final ExcelSheet MOVING = ExcelSheet.of("이동수업", required(GROUP, 20), required(CLASS, 24),
			required(HOURS, 12), optional(BLOCKS, 14), optional(FIXED, 20), required(SUBJECT, 20),
			required(TEACHER, 28), optional(ROOM, 20));

	static final List<String> GUIDE = List.of("Uranus School 기초 자료 양식", "",
			"* 표시가 있는 칸은 반드시 채워 주세요. 머리글과 시트 이름은 바꾸지 마세요.",
			"이미 등록된 자료는 채워진 상태로 내려받습니다. 고친 뒤 그대로 올리면 바뀐 내용만 저장합니다.",
			"이름이 같은 자료는 수정하고, 없는 자료는 추가합니다. 파일에서 행을 지워도 등록된 자료는 삭제되지 않습니다.",
			"오류가 하나라도 있으면 아무것도 저장하지 않고 고칠 곳을 모두 알려드립니다.", "", "[교사]",
			"이름이 같은 교사가 있으면 '구분'에 서로 다른 표시를 적습니다. 예: 수학",
			"다른 시트에서는 구분을 괄호로 붙여 적습니다. 예: 김민수(수학)", "수업 불가 시간은 요일과 교시로 적습니다. 예: 월1, 금5-7",
			"하루 최대 수업과 최대 연속 수업을 비워 두면 학교 기본값을 사용합니다.", "", "[수업] 한 학급이 함께 듣는 수업",
			"학급은 학년-반으로 적습니다. 예: 1-2", "교사가 여러 명이면 쉼표로 나눕니다. 예: 김민수(수학), 이영희",
			"연속 수업은 주당 시수를 나누는 방식입니다. 주 3시간을 2시간 연속과 1시간으로 나누면 2+1, 비워 두면 모두 1시간씩입니다.",
			"교실을 비워 두면 학급 교실에서 수업합니다.", "고정 시간은 연속 수업에서 나눈 순서대로 적고, 고정하지 않는 것은 -로 둡니다. 예: 월3, -",
			"", "[이동수업] 여러 학급이 같은 시간에 과목별로 나뉘어 듣는 수업", "분반마다 한 행씩 적고, 같은 묶음은 묶음 이름을 똑같이 적습니다.",
			"학급, 주당 시수, 연속 수업, 고정 시간은 묶음의 첫 행에만 적어도 됩니다. 학급은 쉼표로 나눕니다. 예: 2-1, 2-2, 2-3");

	private MasterDataSheets() {
	}

}
