package com.uranus.school.account;

import java.util.UUID;

public record Account(UUID id, UUID schoolId, Role role, String loginId, String name, String passwordHash,
		boolean mustChangePassword, boolean active, boolean locked) {
}
