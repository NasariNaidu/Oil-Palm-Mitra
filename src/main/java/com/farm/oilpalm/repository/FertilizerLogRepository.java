package com.farm.oilpalm.repository;
import com.farm.oilpalm.model.FertilizerLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.time.LocalDate;
public interface FertilizerLogRepository extends JpaRepository<FertilizerLog, Long> {
    @Query("SELECT MAX(f.appliedDate) FROM FertilizerLog f WHERE f.farmId = :farmId AND f.fertilizerType = :type")
    LocalDate findLastAppliedDate(Long farmId, String type);
    @Query("SELECT COALESCE(SUM(f.totalKg), 0) FROM FertilizerLog f WHERE f.farmId = :farmId AND f.fertilizerType = :type AND f.appliedDate >= :since")
    Double sumKgSince(Long farmId, String type, LocalDate since);
}
