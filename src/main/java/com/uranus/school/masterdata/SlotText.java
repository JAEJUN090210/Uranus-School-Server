package com.uranus.school.masterdata;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 요일과 교시를 "월1", "금5-7"처럼 적는 방식. */
final class SlotText {

	static final String DAYS = "월화수목금";

	private static final Pattern RANGE = Pattern.compile("([" + DAYS + "])\\s*(\\d{1,2})(?:\\s*[-~]\\s*(\\d{1,2}))?");

	private static final int MAX_PERIOD = 10;

	private SlotText() {
	}

	/** 형식이 맞지 않으면 빈 값을 반환한다. */
	static Optional<List<Slot>> parse(String text) {
		List<Slot> slots = new ArrayList<>();
		for (String part : split(text)) {
			Matcher matcher = RANGE.matcher(part);
			if (!matcher.matches()) {
				return Optional.empty();
			}
			int from = Integer.parseInt(matcher.group(2));
			int to = matcher.group(3) == null ? from : Integer.parseInt(matcher.group(3));
			if (from < 1 || to < from || to > MAX_PERIOD) {
				return Optional.empty();
			}
			for (int period = from; period <= to; period++) {
				slots.add(new Slot(DAYS.indexOf(matcher.group(1)) + 1, period));
			}
		}
		return Optional.of(slots.stream().distinct().toList());
	}

	static String format(Slot slot) {
		return DAYS.charAt(slot.day() - 1) + "" + slot.period();
	}

	static String format(List<Slot> slots) {
		List<String> parts = new ArrayList<>();
		for (int day = 1; day <= DAYS.length(); day++) {
			TreeSet<Integer> periods = new TreeSet<>();
			for (Slot slot : slots) {
				if (slot.day() == day) {
					periods.add(slot.period());
				}
			}
			while (!periods.isEmpty()) {
				int from = periods.pollFirst();
				int to = from;
				while (periods.remove(to + 1)) {
					to++;
				}
				parts.add(DAYS.charAt(day - 1) + "" + from + (to > from ? "-" + to : ""));
			}
		}
		return String.join(", ", parts);
	}

	static List<String> split(String text) {
		return java.util.Arrays.stream(text.split("[,\\n]")).map(String::strip).filter(part -> !part.isEmpty()).toList();
	}

}
