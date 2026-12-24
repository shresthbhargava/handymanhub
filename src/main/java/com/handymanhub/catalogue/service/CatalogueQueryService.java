package com.handymanhub.catalogue.service;

import com.handymanhub.catalogue.dto.TaskResponseDto;
import com.handymanhub.catalogue.dto.TradeResponseDto;
import com.handymanhub.catalogue.model.Task;
import com.handymanhub.catalogue.model.Trade;
import com.handymanhub.catalogue.repository.TaskRepository;
import com.handymanhub.catalogue.repository.TradeRepository;
import com.handymanhub.shared.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class CatalogueQueryService {

    private final TradeRepository tradeRepository;
    private final TaskRepository taskRepository;

    public CatalogueQueryService(TradeRepository tradeRepository, TaskRepository taskRepository) {
        this.tradeRepository = tradeRepository;
        this.taskRepository = taskRepository;
    }

    public List<TradeResponseDto> listTrades() {
        return tradeRepository.findAll().stream().map(this::toDto).toList();
    }

    public List<TaskResponseDto> listTasks(String tradeCode) {
        Trade trade = tradeRepository.findByCode(tradeCode)
                .orElseThrow(() -> new ResourceNotFoundException("Trade not found: " + tradeCode));
        return taskRepository.findByTradeIdOrderByDifficultyAscCodeAsc(trade.getId())
                .stream().map(this::toDto).toList();
    }

    private TradeResponseDto toDto(Trade t) {
        return new TradeResponseDto(t.getId(), t.getCode(), t.getNameEn(), t.getNameHi());
    }

    private TaskResponseDto toDto(Task k) {
        return new TaskResponseDto(k.getId(), k.getCode(), k.getNameEn(), k.getNameHi(),
                k.getDifficulty(), k.getSafetyCritical(), k.getNosCode(), k.getRubricJson());
    }
}
