package com.uranus.school.developer;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 개발자 포털에 가입한 사람.
 *
 * @param block 운영자가 제한하지 않았으면 null
 */
record Developer(UUID id, String githubLogin, String name, Stop block, OffsetDateTime createdAt) {
}
