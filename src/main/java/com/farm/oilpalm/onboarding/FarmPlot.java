package com.farm.oilpalm.onboarding;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "farm_plots")
public class FarmPlot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "farmer_id", nullable = false)
    private Long farmerId;

    @Column(name = "plot_name", nullable = false)
    private String plotName = "Main Plot";

    @Column(name = "plant_count", nullable = false)
    private int plantCount;

    @Column(name = "planted_month", nullable = false)
    private LocalDate plantedMonth;

    @Column(name = "water_source")
    private String waterSource;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Long getFarmerId() { return farmerId; }
    public void setFarmerId(Long farmerId) { this.farmerId = farmerId; }
    public String getPlotName() { return plotName; }
    public void setPlotName(String plotName) { this.plotName = plotName; }
    public int getPlantCount() { return plantCount; }
    public void setPlantCount(int plantCount) { this.plantCount = plantCount; }
    public LocalDate getPlantedMonth() { return plantedMonth; }
    public void setPlantedMonth(LocalDate plantedMonth) { this.plantedMonth = plantedMonth; }
    public String getWaterSource() { return waterSource; }
    public void setWaterSource(String waterSource) { this.waterSource = waterSource; }
    public Instant getCreatedAt() { return createdAt; }
}
