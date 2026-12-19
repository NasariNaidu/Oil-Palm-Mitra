package com.farm.oilpalm.model;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDate;
@Entity @Table(name = "irrigation_logs") @Data
public class IrrigationLog {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private Long farmId; private LocalDate irrigatedDate; private String source;
    private Double rainfallMm; private LocalDate nextDueDate;
}
