package com.uranus.school;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import tools.jackson.databind.JsonNode;

import com.uranus.school.ApiClient.FileResponse;
import com.uranus.school.ApiClient.Response;
import com.uranus.school.ApiClient.TestSchool;

import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

@IntegrationTest
class ExcelTests {

	@Autowired
	private ApiClient api;

	private TestSchool school;

	private String term;

	@BeforeEach
	void createTerm() {
		school = api.newSchool();
		term = "/terms/" + call(HttpMethod.POST, "/terms",
				Map.of("schoolYear", 2090, "semester", 1, "startsOn", "2090-03-02", "endsOn", "2090-07-20"))
			.text("id");
		List<Map<String, String>> periods = new ArrayList<>();
		for (int hour = 9; hour < 13; hour++) {
			periods.add(Map.of("startsAt", "%02d:00".formatted(hour), "endsAt", "%02d:50".formatted(hour)));
		}
		call(HttpMethod.PUT, term + "/schedule",
				Map.of("periods", periods, "grades", List.of(Map.of("grade", 1, "periodsByDay", List.of(4, 4, 3, 4, 4)))));
	}

	@Test
	void importsEverythingAndRoundTripsWithoutChanges() throws IOException {
		FileResponse imported = upload(edit(template(), this::fillSample));
		assertThat(imported.status()).as(new String(imported.content())).isEqualTo(200);
		assertCount(imported, "teachers", 4, 0, 0);
		assertCount(imported, "classes", 2, 0, 0);
		assertCount(imported, "lessons", 4, 0, 0);

		JsonNode lessons = get(term + "/lessons");
		JsonNode korean = lessons.get(0);
		assertThat(korean.path("blocks").toString()).isEqualTo("[2,1]");
		assertThat(korean.path("fixedSlots").toString()).isEqualTo("[{\"block\":1,\"day\":3,\"period\":3}]");
		assertThat(korean.path("sections").get(0).path("teacherIds").size()).isEqualTo(2);
		JsonNode moving = lessons.get(3);
		assertThat(moving.path("name").asString()).isEqualTo("선택 A");
		assertThat(moving.path("classIds").size()).isEqualTo(2);
		assertThat(moving.path("sections").size()).isEqualTo(2);
		assertThat(moving.path("blocks").toString()).isEqualTo("[1,1]");
		JsonNode condition = get(term + "/teacher-conditions").get(0);
		assertThat(condition.path("maxDailyLessons").asInt()).isEqualTo(4);
		assertThat(condition.path("unavailable").size()).isEqualTo(3);

		// 내려받은 파일을 그대로 올리면 바뀌는 것이 없다.
		FileResponse again = upload(template());
		assertCount(again, "teachers", 0, 0, 4);
		assertCount(again, "subjects", 0, 0, 3);
		assertCount(again, "rooms", 0, 0, 3);
		assertCount(again, "classes", 0, 0, 2);
		assertCount(again, "lessons", 0, 0, 4);
	}

	@Test
	void changesExistingRowsAndKeepsDataMissingFromTheFile() throws IOException {
		upload(edit(template(), this::fillSample));
		String lessonId = get(term + "/lessons").get(1).path("id").asString();

		FileResponse result = upload(edit(template(), workbook -> {
			XSSFSheet lessons = workbook.getSheet("수업");
			int math = find(lessons, 1, "수학");
			lessons.getRow(math).getCell(2).setCellValue("이영희");
			lessons.removeRow(lessons.getRow(find(lessons, 1, "국어")));
			// 두 학급의 교실을 서로 바꾼다.
			workbook.getSheet("학급").getRow(1).getCell(2).setCellValue("1-2 교실");
			workbook.getSheet("학급").getRow(2).getCell(2).setCellValue("1-1 교실");
		}));

		assertThat(result.status()).as(new String(result.content())).isEqualTo(200);
		assertCount(result, "lessons", 0, 1, 2);
		assertCount(result, "classes", 0, 2, 0);
		JsonNode lessons = get(term + "/lessons");
		assertThat(lessons.size()).as("지운 행의 수업도 남는다").isEqualTo(4);
		assertThat(lessons.get(1).path("id").asString()).as("교사가 바뀌어도 같은 수업이다").isEqualTo(lessonId);
	}

	@Test
	void reportsEveryErrorAndSavesNothing() throws IOException {
		FileResponse result = upload(edit(template(), workbook -> {
			fillSample(workbook);
			row(workbook, "교사", "김민수", "수학");
			row(workbook, "교사", "최교사", "", "없는과목", "", "", "월요일");
			row(workbook, "학급", "1", "3", "1-1 교실");
			row(workbook, "수업", "1-9", "국어", "이영희", "2");
			row(workbook, "수업", "1-2", "국어", "김민수", "3", "2+2");
			row(workbook, "이동수업", "선택 A", "", "5", "", "", "영어", "박교사");
		}));

		assertThat(result.status()).isEqualTo(400);
		assertThat(result.json().path("code").asString()).isEqualTo("EXCEL_INVALID");
		List<String> errors = new ArrayList<>();
		result.json()
			.path("issues")
			.forEach(issue -> errors.add(issue.path("sheet").asString() + issue.path("row").asInt() + ":"
					+ issue.path("column").asString("")));
		assertThat(errors).contains("교사6:구분", "교사7:담당 과목", "교사7:수업 불가 시간", "학급4:학급 교실", "수업5:학급", "수업6:교사", "수업6:연속 수업",
				"이동수업4:주당 시수");
		assertThat(result.json().path("issues").toString()).contains("'김민수'는 구분을 함께 적어 주세요");
		for (String path : List.of("/teachers", "/subjects", "/rooms", term + "/classes", term + "/lessons")) {
			assertThat(get(path).size()).as(path).isZero();
		}
	}

	@Test
	void appliesTheSameLessonRulesAsTheApp() throws IOException {
		// 수요일은 3교시까지라 3교시에 2시간 연속 수업을 시작할 수 없다.
		FileResponse result = upload(edit(template(), workbook -> {
			fillSample(workbook);
			row(workbook, "수업", "1-2", "영어", "이영희", "2", "2", "", "수3");
		}));

		assertThat(result.json().path("issues").toString()).contains("\"row\":5", "고정한 시간이 그날의 마지막 교시를 넘습니다.");
		assertThat(get("/teachers").size()).isZero();
	}

	@Test
	void understandsClassNamesThatExcelTurnedIntoDates() throws IOException {
		FileResponse result = upload(edit(template(), workbook -> {
			fillSample(workbook);
			var cell = workbook.getSheet("수업").getRow(3).getCell(0);
			var date = workbook.createCellStyle();
			date.setDataFormat((short) 14);
			cell.setCellStyle(date);
			cell.setCellValue(LocalDate.of(2026, 1, 2));
		}));

		assertThat(result.status()).as(new String(result.content())).isEqualTo(200);
	}

	@Test
	void rejectsFilesThatAreNotExcel() {
		assertThat(upload("이름,과목".getBytes()).json().path("code").asString()).isEqualTo("INVALID_REQUEST");
		assertThat(upload(new byte[0]).status()).isEqualTo(400);
	}

	@Test
	void issuesAccountsOnceForFilledRowsOnly() throws IOException {
		upload(edit(template(), this::fillSample));
		byte[] form = api.download("/admin/accounts/excel", school.adminToken()).content();

		FileResponse rejected = api.upload("/admin/accounts/excel", school.adminToken(), edit(form, workbook -> {
			setLoginId(workbook, "이영희", "Lee.YH");
			setLoginId(workbook, "박교사", "admin");
		}));
		assertThat(rejected.json().path("issues").size()).isEqualTo(1);
		assertThat(get("/accounts").size()).as("관리자 계정만 있다").isEqualTo(1);

		FileResponse issued = api.upload("/admin/accounts/excel", school.adminToken(), edit(form, workbook -> {
			setLoginId(workbook, "이영희", "Lee.YH");
			setLoginId(workbook, "김민수(수학)", "kim.math");
		}));
		assertThat(issued.status()).as(new String(issued.content())).isEqualTo(200);
		try (XSSFWorkbook workbook = open(issued.content())) {
			XSSFSheet sheet = workbook.getSheetAt(0);
			assertThat(sheet.getLastRowNum()).isEqualTo(2);
			for (int i = 1; i <= 2; i++) {
				assertThat(api.login(text(sheet, i, 1), text(sheet, i, 2), text(sheet, i, 3)).status()).isEqualTo(200);
			}
		}
		assertThat(open(api.download("/admin/accounts/excel", school.adminToken()).content()).getSheet("계정")
			.getLastRowNum()).as("계정이 없는 교사만 남는다").isEqualTo(2);
	}

	@Test
	void exportsTimetableByClassAndTeacher() throws Exception {
		upload(edit(template(), this::fillSample));
		String id = call(HttpMethod.POST, term + "/timetables", Map.of("name", "1차 시간표", "minutes", 1)).text("id");
		for (int i = 0; i < 200 && !get("/timetables/" + id).path("timetable").path("status").asString().equals("DONE"); i++) {
			Thread.sleep(100);
		}

		FileResponse file = api.download("/admin/timetables/" + id + "/excel", school.adminToken());

		assertThat(file.status()).isEqualTo(200);
		// 인쇄 모양을 직접 확인할 수 있도록 남긴다.
		Files.write(Path.of("build", "timetable-sample.xlsx"), file.content());
		try (XSSFWorkbook workbook = open(file.content())) {
			XSSFSheet classes = workbook.getSheet("학급별");
			assertThat(text(classes, 0, 0)).isEqualTo("1학년 1반 시간표 - 1차 시간표");
			assertThat(text(classes, 4, 3)).as("고정한 수요일 3교시").contains("국어", "김민수(수학)", "이영희", "1-1 교실");
			XSSFSheet all = workbook.getSheet("전체 교사");
			int lee = find(all, 0, "이영희");
			assertThat(text(all, lee, 21)).as("이영희의 주당 시수").isEqualTo("5");
			assertThat(workbook.getSheet("교사별").getLastRowNum()).as("교사 3명의 표").isEqualTo(19);
		}
	}

	private void fillSample(XSSFWorkbook workbook) {
		row(workbook, "교사", "김민수", "수학", "수학, 국어", "4", "", "월1, 금3-4");
		row(workbook, "교사", "김민수", "영어", "영어");
		row(workbook, "교사", "이영희", "", "국어");
		row(workbook, "교사", "박교사");
		row(workbook, "과목", "국어", "국");
		row(workbook, "과목", "수학");
		row(workbook, "과목", "영어");
		row(workbook, "교실", "1-1 교실");
		row(workbook, "교실", "1-2 교실");
		row(workbook, "교실", "과학실", "특별실");
		row(workbook, "학급", "1", "1", "1-1 교실");
		row(workbook, "학급", "1", "2", "1-2 교실");
		row(workbook, "수업", "1-1", "국어", "김민수(수학), 이영희", "3", "2+1", "", "-, 수3");
		row(workbook, "수업", "1-1", "수학", "김민수(수학)", "2");
		row(workbook, "수업", "1-2", "국어", "이영희", "2", "", "과학실");
		row(workbook, "이동수업", "선택 A", "1-1, 1-2", "2", "", "", "수학", "김민수(수학)", "1-1 교실");
		row(workbook, "이동수업", "선택 A", "", "", "", "", "영어", "김민수(영어)", "1-2 교실");
	}

	private static void row(XSSFWorkbook workbook, String sheetName, String... values) {
		XSSFSheet sheet = workbook.getSheet(sheetName);
		var row = sheet.createRow(sheet.getLastRowNum() + 1);
		for (int i = 0; i < values.length; i++) {
			row.createCell(i).setCellValue(values[i]);
		}
	}

	private static void setLoginId(XSSFWorkbook workbook, String teacher, String loginId) {
		XSSFSheet sheet = workbook.getSheet("계정");
		sheet.getRow(find(sheet, 0, teacher)).createCell(1).setCellValue(loginId);
	}

	private static int find(XSSFSheet sheet, int column, String value) {
		for (int i = 0; i <= sheet.getLastRowNum(); i++) {
			if (sheet.getRow(i) != null && text(sheet, i, column).equals(value)) {
				return i;
			}
		}
		throw new AssertionError(value + "이(가) 없습니다.");
	}

	private static String text(XSSFSheet sheet, int row, int column) {
		return new DataFormatter().formatCellValue(sheet.getRow(row).getCell(column));
	}

	private static XSSFWorkbook open(byte[] content) throws IOException {
		return new XSSFWorkbook(new ByteArrayInputStream(content));
	}

	private static byte[] edit(byte[] content, Consumer<XSSFWorkbook> change) throws IOException {
		try (XSSFWorkbook workbook = open(content); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			change.accept(workbook);
			workbook.write(output);
			return output.toByteArray();
		}
	}

	private static void assertCount(FileResponse response, String kind, int created, int updated, int unchanged) {
		assertThat(response.json().path(kind).toString()).as(kind)
			.isEqualTo("{\"created\":%d,\"updated\":%d,\"unchanged\":%d}".formatted(created, updated, unchanged));
	}

	private byte[] template() {
		return api.download("/admin" + term + "/excel", school.adminToken()).content();
	}

	private FileResponse upload(byte[] file) {
		return api.upload("/admin" + term + "/excel", school.adminToken(), file);
	}

	private JsonNode get(String path) {
		return call(HttpMethod.GET, path, null).body();
	}

	private Response call(HttpMethod method, String path, Map<String, ?> body) {
		return api.call(method, "/admin" + path, school.adminToken(), body);
	}

}
