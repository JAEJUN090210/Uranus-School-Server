package com.uranus.school.timetable.solver;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.SequencedCollection;
import java.util.random.RandomGenerator;

import ai.timefold.solver.core.impl.heuristic.move.AbstractSelectorBasedMove;
import ai.timefold.solver.core.impl.heuristic.selector.move.factory.MoveIteratorFactory;
import ai.timefold.solver.core.impl.score.director.ScoreDirector;
import ai.timefold.solver.core.impl.score.director.VariableDescriptorAwareScoreDirector;

import com.uranus.school.masterdata.Slot;

/**
 * 수업 하나를 옮기고, 그 자리에서 충돌하는 수업을 원래 자리로 보내는 일을 충돌이 없어질 때까지 이어 간다.
 * 빈 교시가 없는 학급이나 여러 학급이 묶인 이동수업은 수업 두 개를 맞바꾸는 것만으로는 옮기기 어렵다.
 */
public class ChainMove extends AbstractSelectorBasedMove<BlockPlan> {

	private final Map<Block, Slot> targets;

	private ChainMove(Map<Block, Slot> targets) {
		this.targets = targets;
	}

	@Override
	protected void execute(VariableDescriptorAwareScoreDirector<BlockPlan> scoreDirector) {
		targets.forEach((block, start) -> {
			scoreDirector.beforeVariableChanged(block, "start");
			block.setStart(start);
			scoreDirector.afterVariableChanged(block, "start");
		});
	}

	@Override
	public SequencedCollection<Object> getPlanningEntities() {
		return new ArrayList<>(targets.keySet());
	}

	@Override
	public SequencedCollection<Object> getPlanningValues() {
		return new ArrayList<>(targets.values());
	}

	@Override
	public String toString() {
		return "ChainMove" + targets.size();
	}

	/** 옮길 수 없으면 null을 반환한다. */
	private static ChainMove create(List<Block> blocks, Block first, Slot target) {
		Slot origin = first.getStart();
		int length = first.length();
		if (first.isPinned() || origin.equals(target)
				|| origin.day().equals(target.day()) && Math.abs(origin.period() - target.period()) < length) {
			return null;
		}
		List<Block> candidates = new ArrayList<>();
		for (Block block : blocks) {
			if (block != first && (overlaps(block, origin, length) || overlaps(block, target, length))) {
				candidates.add(block);
			}
		}
		Map<Block, Slot> targets = new java.util.LinkedHashMap<>();
		targets.put(first, target);
		List<Block> queue = new ArrayList<>(List.of(first));
		for (int i = 0; i < queue.size(); i++) {
			Block moved = queue.get(i);
			Slot to = targets.get(moved);
			for (Iterator<Block> iterator = candidates.iterator(); iterator.hasNext();) {
				Block other = iterator.next();
				if (!overlaps(other, to, moved.length()) || !moved.sharesResource(other)) {
					continue;
				}
				boolean fromTarget = overlaps(other, target, length);
				Slot from = fromTarget ? target : origin;
				Slot back = fromTarget ? origin : target;
				int offset = other.getPeriod() - from.period();
				if (other.isPinned() || offset < 0 || offset + other.length() > length) {
					return null;
				}
				Slot newStart = new Slot(back.day(), back.period() + offset);
				if (!other.canStartAt(newStart)) {
					return null;
				}
				targets.put(other, newStart);
				queue.add(other);
				iterator.remove();
			}
		}
		return new ChainMove(targets);
	}

	private static boolean overlaps(Block block, Slot start, int length) {
		return block.getDay() == start.day() && block.getPeriod() < start.period() + length
				&& start.period() < block.getEnd();
	}

	public static class Factory implements MoveIteratorFactory<BlockPlan, ChainMove> {

		private static final int ATTEMPTS = 100;

		@Override
		public long getSize(ScoreDirector<BlockPlan> scoreDirector) {
			return scoreDirector.getWorkingSolution().getBlocks().size() * 30L;
		}

		@Override
		public Iterator<ChainMove> createOriginalMoveIterator(ScoreDirector<BlockPlan> scoreDirector) {
			throw new UnsupportedOperationException();
		}

		@Override
		public Iterator<ChainMove> createRandomMoveIterator(ScoreDirector<BlockPlan> scoreDirector,
				RandomGenerator random) {
			List<Block> blocks = scoreDirector.getWorkingSolution().getBlocks();
			return new Iterator<>() {

				private ChainMove next;

				@Override
				public boolean hasNext() {
					for (int attempt = 0; next == null && attempt < ATTEMPTS; attempt++) {
						Block block = blocks.get(random.nextInt(blocks.size()));
						if (!block.getStarts().isEmpty()) {
							next = create(blocks, block, block.getStarts().get(random.nextInt(block.getStarts().size())));
						}
					}
					return next != null;
				}

				@Override
				public ChainMove next() {
					if (!hasNext()) {
						throw new java.util.NoSuchElementException();
					}
					ChainMove move = next;
					next = null;
					return move;
				}

			};
		}

	}

}
