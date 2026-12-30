package com.uranus.school.timetable.solver;

import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import ai.timefold.solver.core.api.domain.common.PlanningId;
import ai.timefold.solver.core.api.domain.entity.PlanningEntity;
import ai.timefold.solver.core.api.domain.entity.PlanningPin;
import ai.timefold.solver.core.api.domain.valuerange.ValueRangeProvider;
import ai.timefold.solver.core.api.domain.variable.PlanningVariable;

import com.uranus.school.masterdata.Slot;

@PlanningEntity(comparatorClass = Block.Difficulty.class)
public class Block {

	/** 여러 학급이 함께 움직이거나 놓을 수 있는 곳이 적은 수업부터 배치한다. */
	public static class Difficulty implements Comparator<Block> {

		@Override
		public int compare(Block a, Block b) {
			return Comparator.comparingInt((Block block) -> block.resources.length * block.length)
				.thenComparing(block -> -block.starts.size())
				.thenComparing(block -> block.id)
				.compare(a, b);
		}

	}

	@PlanningId
	private UUID id;

	private int length;

	/** 동시에 한 수업에만 쓸 수 있는 학급, 교사, 교실의 번호. 오름차순이다. */
	private int[] resources;

	private long[] resourceBits;

	private long startBits;

	private List<TeacherLimit> teachers;

	private List<String> subjectKeys;

	@ValueRangeProvider(id = "starts")
	private List<Slot> starts;

	@PlanningVariable(valueRangeProviderRefs = "starts")
	private Slot start;

	@PlanningPin
	private boolean pinned;

	public Block() {
	}

	Block(UUID id, int length, BitSet resources, int resourceCount, List<TeacherLimit> teachers,
			List<String> subjectKeys, List<Slot> starts, Slot start, boolean pinned) {
		this.id = id;
		this.length = length;
		this.resources = resources.stream().toArray();
		this.resourceBits = java.util.Arrays.copyOf(resources.toLongArray(), (resourceCount + 63) / 64);
		this.teachers = teachers;
		this.subjectKeys = subjectKeys;
		this.starts = starts;
		starts.forEach(slot -> this.startBits |= bit(slot));
		this.start = start;
		this.pinned = pinned;
	}

	public UUID getId() {
		return id;
	}

	public void setId(UUID id) {
		this.id = id;
	}

	public Slot getStart() {
		return start;
	}

	public void setStart(Slot start) {
		this.start = start;
	}

	public List<Slot> getStarts() {
		return starts;
	}

	public void setStarts(List<Slot> starts) {
		this.starts = starts;
	}

	public boolean isPinned() {
		return pinned;
	}

	public void setPinned(boolean pinned) {
		this.pinned = pinned;
	}

	int length() {
		return length;
	}

	List<TeacherLimit> teachers() {
		return teachers;
	}

	List<String> subjectKeys() {
		return subjectKeys;
	}

	int getDay() {
		return start.day();
	}

	int getPeriod() {
		return start.period();
	}

	int getEnd() {
		return start.period() + length;
	}

	boolean canStartAt(Slot slot) {
		return (startBits & bit(slot)) != 0;
	}

	private static long bit(Slot slot) {
		return 1L << ((slot.day() - 1) * 12 + slot.period());
	}

	boolean sharesResource(Block other) {
		for (int i = 0; i < resourceBits.length; i++) {
			if ((resourceBits[i] & other.resourceBits[i]) != 0) {
				return true;
			}
		}
		return false;
	}

	/** 함께 쓰는 학급, 교사, 교실 수와 겹친 교시 수의 곱. */
	long conflictWith(Block other) {
		int shared = 0;
		for (int i = 0; i < resourceBits.length; i++) {
			shared += Long.bitCount(resourceBits[i] & other.resourceBits[i]);
		}
		return (long) shared * (Math.min(getEnd(), other.getEnd()) - Math.max(getPeriod(), other.getPeriod()));
	}

}
