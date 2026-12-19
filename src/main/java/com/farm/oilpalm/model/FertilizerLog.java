package com.farm.oilpalm.model;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDate;
@Entity @Table(name = "fertilizer_logs") @Data
public class FertilizerLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private Long farmId; private LocalDate appliedDate; private String fertilizerType;
    private Double bagsCount; private Double totalKg; private Double perPlantGrams;
    private Double costInr; private String notes;
}
