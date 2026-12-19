package com.farm.oilpalm.model;
import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDate;
@Entity @Table(name = "field_observations") @Data
public class FieldObservation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private Long farmId; private LocalDate observedDate; private String observationType;
    private String rawInput; private String aiDiagnosis; private Double harvestTons;
}
