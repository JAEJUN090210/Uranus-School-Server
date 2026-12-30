package com.uranus.school.account;

import java.util.UUID;

/** 관리 화면에 보여주는 계정 정보. */
public record AccountView(UUID id, Role role, String loginId, String name, boolean active, boolean mustChangePassword,
		boolean locked) {
}
