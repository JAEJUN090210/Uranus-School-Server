package com.uranus.school.excel;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.web.multipart.MultipartFile;

import com.uranus.school.common.ApiException;

/** 올린 엑셀 파일을 머리글이 있는 표로 읽는다. */
public final class ExcelReader implements AutoCloseable {

	private static final int MAX_ROWS = 5000;

	private final XSSFWorkbook workbook;

	private final ExcelErrors errors;

	private ExcelReader(XSSFWorkbook workbook, ExcelErrors errors) {
		this.workbook = workbook;
		this.errors = errors;
	}

	public static ExcelReader open(MultipartFile file, ExcelErrors errors) {
		try (InputStream input = file.getInputStream()) {
			return new ExcelReader(new XSSFWorkbook(input), errors);
		}
		catch (IOException | RuntimeException ex) {
			throw ApiException.invalid("엑셀 파일을 읽을 수 없습니다. 암호가 없는 .xlsx 파일인지 확인해 주세요.");
		}
	}

	/** 시트가 없으면 빈 목록을 반환한다. 머리글이 빠졌으면 오류를 기록한다. */
	public List<ExcelRow> rows(ExcelSheet definition) {
		Sheet sheet = workbook.getSheet(definition.name());
		if (sheet == null) {
			return List.of();
		}
		Map<Integer, String> headers = new HashMap<>();
		Row headerRow = sheet.getRow(0);
		if (headerRow != null) {
			headerRow.forEach(cell -> headers.put(cell.getColumnIndex(), text(cell).replace("*", "").strip()));
		}
		List<String> missing = definition.headers().stream().filter(header -> !headers.containsValue(header)).toList();
		if (!missing.isEmpty()) {
			errors.add(new ExcelErrors.Error(definition.name(), 1, null,
					"머리글이 없습니다: " + String.join(", ", missing) + ". 양식을 새로 내려받아 주세요."));
			return List.of();
		}
		List<ExcelRow> rows = new ArrayList<>();
		for (Row row : sheet) {
			if (row.getRowNum() == 0) {
				continue;
			}
			Map<String, String> values = new HashMap<>();
			headers.forEach((index, header) -> {
				String value = text(row.getCell(index));
				if (!value.isEmpty()) {
					values.put(header, value);
				}
			});
			if (values.isEmpty()) {
				continue;
			}
			if (rows.size() == MAX_ROWS) {
				errors.add(new ExcelErrors.Error(definition.name(), row.getRowNum() + 1, null,
						"한 시트에는 " + MAX_ROWS + "행까지 넣을 수 있습니다."));
				break;
			}
			rows.add(new ExcelRow(definition.name(), row.getRowNum() + 1, values));
		}
		return rows;
	}

	private static String text(Cell cell) {
		if (cell == null) {
			return "";
		}
		CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
		return switch (type) {
			case STRING -> cell.getStringCellValue().strip();
			case NUMERIC -> {
				if (DateUtil.isCellDateFormatted(cell)) {
					// 엑셀은 1-2를 입력하면 1월 2일로 바꾼다. 원래 입력한 학급 이름으로 되돌린다.
					var date = cell.getLocalDateTimeCellValue();
					yield date.getMonthValue() + "-" + date.getDayOfMonth();
				}
				yield BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
			}
			default -> "";
		};
	}

	@Override
	public void close() {
		try {
			workbook.close();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
