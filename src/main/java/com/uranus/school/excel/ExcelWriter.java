package com.uranus.school.excel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** 엑셀 파일을 같은 모양으로 만든다. */
public final class ExcelWriter {

	private static final MediaType XLSX = MediaType
		.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

	private final XSSFWorkbook workbook = new XSSFWorkbook();

	private final CellStyle text = style(false, null, HorizontalAlignment.LEFT, false);

	private final CellStyle header = style(true, IndexedColors.GREY_25_PERCENT, HorizontalAlignment.CENTER, true);

	private final CellStyle cell = style(false, null, HorizontalAlignment.CENTER, true);

	private final CellStyle title = style(true, null, HorizontalAlignment.LEFT, false);

	private CellStyle style(boolean bold, IndexedColors fill, HorizontalAlignment alignment, boolean border) {
		CellStyle style = workbook.createCellStyle();
		Font font = workbook.createFont();
		font.setFontName("맑은 고딕");
		font.setFontHeightInPoints((short) 10);
		font.setBold(bold);
		style.setFont(font);
		style.setAlignment(alignment);
		style.setVerticalAlignment(VerticalAlignment.CENTER);
		style.setWrapText(true);
		// 텍스트 형식이어야 1-2 같은 학급 이름이 날짜로 바뀌지 않는다.
		style.setDataFormat(workbook.createDataFormat().getFormat("@"));
		if (fill != null) {
			style.setFillForegroundColor(fill.getIndex());
			style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
		}
		if (border) {
			style.setBorderTop(BorderStyle.THIN);
			style.setBorderBottom(BorderStyle.THIN);
			style.setBorderLeft(BorderStyle.THIN);
			style.setBorderRight(BorderStyle.THIN);
		}
		return style;
	}

	public CellStyle headerStyle() {
		return header;
	}

	public CellStyle cellStyle() {
		return cell;
	}

	public CellStyle titleStyle() {
		return title;
	}

	public XSSFSheet sheet(String name) {
		return workbook.createSheet(name);
	}

	/** 머리글이 고정된 표. 필수 칸의 머리글에는 *를 붙인다. */
	public void table(ExcelSheet definition, List<List<String>> rows) {
		XSSFSheet sheet = workbook.createSheet(definition.name());
		for (int i = 0; i < definition.columns().size(); i++) {
			var column = definition.columns().get(i);
			sheet.setColumnWidth(i, column.width() * 256);
			sheet.setDefaultColumnStyle(i, text);
		}
		row(sheet, 0, definition.columns().stream().map(c -> c.header() + (c.required() ? "*" : "")).toList(), header);
		for (int i = 0; i < rows.size(); i++) {
			row(sheet, i + 1, rows.get(i), text);
		}
		sheet.createFreezePane(0, 1);
	}

	public void lines(String name, List<String> lines) {
		XSSFSheet sheet = workbook.createSheet(name);
		sheet.setColumnWidth(0, 110 * 256);
		for (int i = 0; i < lines.size(); i++) {
			row(sheet, i, List.of(lines.get(i)), i == 0 ? title : text);
		}
	}

	public void row(XSSFSheet sheet, int index, List<String> values, CellStyle style) {
		var row = sheet.createRow(index);
		for (int i = 0; i < values.size(); i++) {
			var target = row.createCell(i);
			target.setCellStyle(style);
			if (values.get(i) != null && !values.get(i).isEmpty()) {
				target.setCellValue(values.get(i));
			}
		}
	}

	public ResponseEntity<byte[]> toResponse(String fileName) {
		try (workbook; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			workbook.write(output);
			return ResponseEntity.ok()
				.contentType(XLSX)
				.header(HttpHeaders.CONTENT_DISPOSITION,
						ContentDisposition.attachment()
							.filename(fileName + ".xlsx", StandardCharsets.UTF_8)
							.build()
							.toString())
				.body(output.toByteArray());
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
