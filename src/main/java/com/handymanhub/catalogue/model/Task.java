package com.handymanhub.catalogue.model;

import jakarta.persistence.*;

// A unit of work in a trade that a mentor can assess.
@Entity
@Table(name = "tasks")
public class Task {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trade_id", nullable = false)
    private Long tradeId;

    @Column(nullable = false, unique = true, length = 60)
    private String code;

    @Column(name = "name_en", nullable = false, length = 150)
    private String nameEn;

    @Column(name = "name_hi", nullable = false, length = 150)
    private String nameHi;

    // 1–5; the base weight of this task's evidence in the competency score.
    @Column(nullable = false)
    private Integer difficulty;

    // National Occupational Standard code; filled in with the pilot mentors.
    @Column(name = "nos_code", length = 30)
    private String nosCode;

    @Column(name = "rubric_json", columnDefinition = "TEXT")
    private String rubricJson;

    // A failed safety-critical task caps a worker's trade level.
    @Column(name = "safety_critical", nullable = false)
    private Boolean safetyCritical = false;

    public Task() {}

    public Long getId()                              { return id; }
    public Long getTradeId()                         { return tradeId; }
    public void setTradeId(Long tradeId)             { this.tradeId = tradeId; }
    public String getCode()                          { return code; }
    public void setCode(String code)                 { this.code = code; }
    public String getNameEn()                        { return nameEn; }
    public void setNameEn(String nameEn)             { this.nameEn = nameEn; }
    public String getNameHi()                        { return nameHi; }
    public void setNameHi(String nameHi)             { this.nameHi = nameHi; }
    public Integer getDifficulty()                   { return difficulty; }
    public void setDifficulty(Integer difficulty)    { this.difficulty = difficulty; }
    public String getNosCode()                       { return nosCode; }
    public void setNosCode(String nosCode)           { this.nosCode = nosCode; }
    public String getRubricJson()                    { return rubricJson; }
    public void setRubricJson(String rubricJson)     { this.rubricJson = rubricJson; }
    public Boolean getSafetyCritical()               { return safetyCritical; }
    public void setSafetyCritical(Boolean safety)    { this.safetyCritical = safety; }
}
