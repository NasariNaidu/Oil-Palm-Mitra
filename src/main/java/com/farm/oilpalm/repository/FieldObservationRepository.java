package com.farm.oilpalm.repository;
import com.farm.oilpalm.model.FieldObservation;
import org.springframework.data.jpa.repository.JpaRepository;
public interface FieldObservationRepository extends JpaRepository<FieldObservation, Long> {
    java.util.List<FieldObservation> findByFarmIdOrderByObservedDateDesc(Long farmId);
}
