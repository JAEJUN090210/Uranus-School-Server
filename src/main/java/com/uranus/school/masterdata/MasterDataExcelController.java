package com.uranus.school.masterdata;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.uranus.school.excel.ExcelErrors;
import com.uranus.school.excel.ExcelReader;

/** 학교 관리자: 기초 자료를 엑셀로 내려받고 올린다. */
@RestController
@RequestMapping("/api/v1/admin/terms/{termId}/excel")
class MasterDataExcelController {

	private final SchoolScope scope;

	private final TermService terms;

	private final MasterDataExport export;

	private final MasterDataImport imports;

	MasterDataExcelController(SchoolScope scope, TermService terms, MasterDataExport export,
			MasterDataImport imports) {
		this.scope = scope;
		this.terms = terms;
		this.export = export;
		this.imports = imports;
	}

	@GetMapping
	ResponseEntity<byte[]> download(@PathVariable UUID termId) {
		return scope.call(() -> {
			terms.requireTerm(termId);
			return export.write(termId);
		}).toResponse("기초 자료");
	}

	@PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	MasterDataImport.Result upload(@PathVariable UUID termId, @RequestPart("file") MultipartFile file) {
		ExcelErrors errors = new ExcelErrors();
		try (ExcelReader reader = ExcelReader.open(file, errors)) {
			return scope.call(() -> imports.run(termId, reader, errors));
		}
	}

}
