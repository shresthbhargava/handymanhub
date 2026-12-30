package com.handymanhub.catalogue;

import com.handymanhub.catalogue.repository.TaskRepository;
import com.handymanhub.catalogue.repository.TradeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/** The catalogue's API for other modules. */
@Service
public class TradeCatalogue {

    private final TradeRepository tradeRepository;

    private final TaskRepository taskRepository;

    public TradeCatalogue(TradeRepository tradeRepository, TaskRepository taskRepository) {
        this.tradeRepository = tradeRepository;
        this.taskRepository = taskRepository;
    }

    @Transactional(readOnly = true)
    public boolean tradeExists(Long tradeId) {
        return tradeId != null && tradeRepository.existsById(tradeId);
    }

    @Transactional(readOnly = true)
    public Optional<TradeInfo> findTrade(Long tradeId) {
        return tradeRepository.findById(tradeId)
                .map(t -> new TradeInfo(t.getId(), t.getCode(), t.getNameEn(), t.getNameHi()));
    }

    @Transactional(readOnly = true)
    public Optional<TaskInfo> findTask(Long taskId) {
        return taskRepository.findById(taskId).map(TradeCatalogue::info);
    }

    /** The trade's tasks, easiest first, then by code; empty for an unknown trade. */
    @Transactional(readOnly = true)
    public List<TaskInfo> tasksOf(Long tradeId) {
        return taskRepository.findByTradeIdOrderByDifficultyAscCodeAsc(tradeId).stream()
                .map(TradeCatalogue::info).toList();
    }

    private static TaskInfo info(com.handymanhub.catalogue.model.Task t) {
        return new TaskInfo(t.getId(), t.getTradeId(), t.getCode(), t.getNameEn(), t.getNameHi(),
                t.getDifficulty(), t.getSafetyCritical(), t.getRubricJson());
    }
}
