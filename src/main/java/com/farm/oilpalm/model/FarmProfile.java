package com.farm.oilpalm.model;
import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
@Entity @Table(name = "farm_profile") @Data
public class FarmProfile {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private String ownerName; private String phoneNumber; private Integer palmCount;
    private BigDecimal areaAcres; private LocalDate plantingDate; private String soilType;
    private String irrigationType; private Double latitude; private Double longitude;
}
