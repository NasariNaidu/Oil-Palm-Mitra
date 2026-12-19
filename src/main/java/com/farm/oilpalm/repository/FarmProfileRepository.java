package com.farm.oilpalm.repository;
import com.farm.oilpalm.model.FarmProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface FarmProfileRepository extends JpaRepository<FarmProfile, Long> {
    Optional<FarmProfile> findByPhoneNumber(String phoneNumber);
}
