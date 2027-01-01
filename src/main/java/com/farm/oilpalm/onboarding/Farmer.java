package com.farm.oilpalm.onboarding;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "farmers")
public class Farmer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "wa_phone", nullable = false, unique = true)
    private String waPhone;

    @Column(name = "full_name")
    private String fullName;

    @Column(name = "preferred_lang", nullable = false)
    private String preferredLang = "te";

    @Enumerated(EnumType.STRING)
    @Column(name = "reg_state", nullable = false)
    private RegState regState = RegState.REG_NAME;

    @Column(name = "reg_completed", nullable = false)
    private boolean regCompleted = false;

    @Column(name = "draft_plot_name")
    private String draftPlotName;

    @Column(name = "draft_plant_count")
    private Integer draftPlantCount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public String getWaPhone() { return waPhone; }
    public void setWaPhone(String waPhone) { this.waPhone = waPhone; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getPreferredLang() { return preferredLang; }
    public void setPreferredLang(String preferredLang) { this.preferredLang = preferredLang; }
    public RegState getRegState() { return regState; }
    public void setRegState(RegState regState) { this.regState = regState; }
    public boolean isRegCompleted() { return regCompleted; }
    public void setRegCompleted(boolean regCompleted) { this.regCompleted = regCompleted; }
    public String getDraftPlotName() { return draftPlotName; }
    public void setDraftPlotName(String draftPlotName) { this.draftPlotName = draftPlotName; }
    public Integer getDraftPlantCount() { return draftPlantCount; }
    public void setDraftPlantCount(Integer draftPlantCount) { this.draftPlantCount = draftPlantCount; }
    public Instant getCreatedAt() { return createdAt; }

    private String address;
    private String pincode;
    private String draftAddress;

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getPincode() {
        return pincode;
    }

    public void setPincode(String pincode) {
        this.pincode = pincode;
    }

    public String getDraftAddress() {
        return draftAddress;
    }

    public void setDraftAddress(String draftAddress) {
        this.draftAddress = draftAddress;
    }
}
