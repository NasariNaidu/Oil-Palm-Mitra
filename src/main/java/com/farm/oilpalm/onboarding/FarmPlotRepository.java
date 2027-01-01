package com.farm.oilpalm.onboarding;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FarmPlotRepository extends JpaRepository<FarmPlot, Long> {
    List<FarmPlot> findByFarmerId(Long farmerId);
    java.util.Optional<FarmPlot> findTopByFarmerIdOrderByIdDesc(Long farmerId);
}
