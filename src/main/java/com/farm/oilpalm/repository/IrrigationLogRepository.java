package com.farm.oilpalm.repository;
import com.farm.oilpalm.model.IrrigationLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.time.LocalDate;
public interface IrrigationLogRepository extends JpaRepository<IrrigationLog, Long> {
    @Query("SELECT MAX(i.nextDueDate) FROM IrrigationLog i WHERE i.farmId = :farmId")
    LocalDate findLatestNextDueDate(Long farmId);
}
