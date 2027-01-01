package com.farm.oilpalm.onboarding;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FarmerRepository extends JpaRepository<Farmer, Long> {
    Optional<Farmer> findByWaPhone(String waPhone);
}
