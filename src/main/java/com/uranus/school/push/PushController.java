package com.uranus.school.push;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.uranus.school.auth.CurrentAccount;
import com.uranus.school.common.ApiException;
import com.uranus.school.common.ErrorCode;
import com.uranus.school.database.DatabaseScope;
import com.uranus.school.push.PushDeviceRepository.Wanted;
import com.uranus.school.school.School;
import com.uranus.school.viewing.StudentAccess;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 푸시 알림을 받을 기기의 등록. 앱을 열 때마다 다시 등록하고, 받을 알림이 없으면 등록을 지운다.
 * 기기 주소는 접속 기록에 남지 않도록 본문으로 받는다.
 */
@RestController
@RequestMapping("/api/v1")
class PushController {

	/** Firebase 설치 ID */
	private static final String ADDRESS = "[A-Za-z0-9_-]{20,40}";

	private final DatabaseScope scope;

	private final StudentAccess access;

	private final PushDeviceRepository devices;

	PushController(DatabaseScope scope, StudentAccess access, PushDeviceRepository devices) {
		this.scope = scope;
		this.access = access;
		this.devices = devices;
	}

	record StudentDevice(@NotNull @Pattern(regexp = ADDRESS) String address, @NotNull @Min(1) @Max(6) Integer grade,
			@NotNull @Min(1) Integer number, @NotNull Boolean timetable, @NotNull Boolean notice) {
	}

	record TeacherDevice(@NotNull @Pattern(regexp = ADDRESS) String address, @NotNull Boolean timetable) {
	}

	record Address(@NotNull @Pattern(regexp = ADDRESS) String address) {
	}

	@PutMapping("/student/device")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void saveStudent(@RequestHeader(StudentAccess.SCHOOL_CODE) String code, @Valid @RequestBody StudentDevice device,
			HttpServletRequest request) {
		School school = access.find(code, request);
		Wanted wanted = new Wanted(device.timetable(), device.notice());
		scope.platform(() -> {
			if (wanted.none()) {
				devices.delete(List.of(device.address()));
			}
			else {
				devices.saveStudent(device.address(), school.id(), device.grade(), device.number(), wanted);
			}
			return null;
		});
	}

	/** 학교 코드가 바뀐 뒤에도 지울 수 있게 코드를 받지 않는다. */
	@DeleteMapping("/student/device")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deleteStudent(@Valid @RequestBody Address device) {
		scope.platform(() -> {
			devices.delete(List.of(device.address()));
			return null;
		});
	}

	/** 교사에게는 공지를 알리지 않는다. */
	@PutMapping("/teacher/device")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void saveTeacher(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody TeacherDevice device) {
		CurrentAccount account = CurrentAccount.from(jwt);
		boolean saved = scope.platform(() -> {
			if (!device.timetable()) {
				devices.delete(List.of(device.address()));
				return true;
			}
			return devices.saveTeacher(device.address(), account.sessionId(), new Wanted(true, false));
		});
		if (!saved) {
			throw new ApiException(ErrorCode.UNAUTHENTICATED);
		}
	}

}
