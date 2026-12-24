package com.handymanhub.catalogue.model;

import jakarta.persistence.*;

@Entity
@Table(name = "trades")
public class Trade {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String code;

    @Column(name = "name_en", nullable = false, length = 100)
    private String nameEn;

    @Column(name = "name_hi", nullable = false, length = 100)
    private String nameHi;

    public Trade() {}

    public Long getId()                  { return id; }
    public String getCode()              { return code; }
    public void setCode(String code)     { this.code = code; }
    public String getNameEn()            { return nameEn; }
    public void setNameEn(String nameEn) { this.nameEn = nameEn; }
    public String getNameHi()            { return nameHi; }
    public void setNameHi(String nameHi) { this.nameHi = nameHi; }
}
