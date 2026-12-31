package com.uranus.school.developer;

/** 학교 관리자가 승인해야 하는 조회. 학생 앱과 같은 조회는 모든 키가 할 수 있으므로 여기에 없다. */
public enum ApiPermission {

	/** 교사와 교실의 시간표. 교사 이름을 가리지 않는다. */
	TIMETABLES,
	/** 학기, 일과, 학급, 과목, 교실, 교사, 수업. */
	MASTER_DATA,
	/** 교체, 대강, 보강, 수업 삭제 내역. */
	CHANGES,
	/** 교체, 대강, 보강, 수업 삭제의 사유. CHANGES가 있어야 한다. */
	CHANGE_REASONS,
	/** 학교 설정. */
	SETTINGS,
	/** 공개하기 전의 시간표. */
	DRAFTS

}
