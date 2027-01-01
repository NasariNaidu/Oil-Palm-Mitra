package com.farm.oilpalm.onboarding;

import com.farm.oilpalm.service.WhatsAppClient;
import com.farm.oilpalm.service.WhatsAppMenuBuilder;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {

    private static final DateTimeFormatter MM_YYYY = DateTimeFormatter.ofPattern("MM/yyyy");

    private final FarmerRepository farmerRepository;
    private final FarmPlotRepository farmPlotRepository;
    private final WhatsAppClient whatsAppClient;
    private final WhatsAppMenuBuilder menuBuilder;

    public RegistrationService(
            FarmerRepository farmerRepository,
            FarmPlotRepository farmPlotRepository,
            WhatsAppClient whatsAppClient,
            WhatsAppMenuBuilder menuBuilder) {
        this.farmerRepository = farmerRepository;
        this.farmPlotRepository = farmPlotRepository;
        this.whatsAppClient = whatsAppClient;
        this.menuBuilder = menuBuilder;
    }

    @Transactional
    public Farmer createDraftFarmer(String waPhone, String lang) {
        Farmer farmer = new Farmer();
        farmer.setWaPhone(waPhone);
        farmer.setPreferredLang(normalizeLang(lang));
        farmer.setRegState(RegState.REG_NAME);
        farmer.setRegCompleted(false);
        farmer = farmerRepository.save(farmer);
        sendNamePrompt(farmer);
        return farmer;
    }

    @Transactional
    public void handleOnboardingStep(Farmer farmer, InboundMessage msg) {
        String lang = normalizeLang(farmer.getPreferredLang());
        String rawText = msg.text() == null ? "" : msg.text().trim();

        switch (farmer.getRegState()) {
            case REG_NAME -> {
                if (rawText.isBlank()) {
                    sendNamePrompt(farmer);
                    return;
                }
                farmer.setFullName(rawText);
                farmer.setRegState(RegState.REG_FARM);
                farmerRepository.save(farmer);
                sendFarmPrompt(farmer);
            }

            case REG_FARM -> {
                if (rawText.isBlank()) {
                    sendFarmPrompt(farmer);
                    return;
                }
                farmer.setDraftPlotName(rawText);
                farmer.setRegState(RegState.REG_PLANTS);
                farmerRepository.save(farmer);
                sendPlantsPrompt(farmer);
            }

            case REG_PLANTS -> {
                int plantCount;
                try {
                    plantCount = Integer.parseInt(rawText.replaceAll("[^0-9]", ""));
                    if (plantCount <= 0) {
                        throw new NumberFormatException("non-positive");
                    }
                } catch (NumberFormatException ex) {
                    whatsAppClient.sendText(farmer.getWaPhone(), "en".equals(lang)
                        ? "Please enter a valid number of plants greater than 0."
                        : "దయచేసి 0 కంటే ఎక్కువ సంఖ్యలో చెట్ల సంఖ్య పంపండి.");
                    sendPlantsPrompt(farmer);
                    return;
                }
                farmer.setDraftPlantCount(plantCount);
                farmer.setRegState(RegState.REG_PLANTED_ON);
                farmerRepository.save(farmer);
                sendPlantedOnPrompt(farmer);
            }

            case REG_PLANTED_ON -> {
                LocalDate plantedMonth = parsePlantedMonth(rawText);
                if (plantedMonth == null) {
                    whatsAppClient.sendText(farmer.getWaPhone(), "en".equals(lang)
                        ? "Please enter the date as MM/YYYY (e.g. 07/2023)."
                        : "తేదీ MM/YYYY రూపంలో పంపండి (ఉదా: 07/2023).");
                    sendPlantedOnPrompt(farmer);
                    return;
                }

                FarmPlot plot = new FarmPlot();
                plot.setFarmerId(farmer.getId());
                plot.setPlotName(farmer.getDraftPlotName().trim());
                plot.setPlantCount(farmer.getDraftPlantCount());
                plot.setPlantedMonth(plantedMonth);
                farmPlotRepository.save(plot);

                farmer.setRegState(RegState.REG_ADDRESS);
                farmerRepository.save(farmer);
                sendAddressPrompt(farmer);
            }

            case REG_ADDRESS -> {
                if (rawText.length() < 4) {
                    sendAddressPrompt(farmer);
                    return;
                }
                farmer.setDraftAddress(rawText);
                farmer.setAddress(rawText);
                farmer.setRegState(RegState.REG_PINCODE);
                farmerRepository.save(farmer);
                sendPincodePrompt(farmer);
            }

            case REG_PINCODE -> {
                String digits = rawText.replaceAll("[^0-9]", "");
                if (!digits.matches("\\d{6}")) {
                    whatsAppClient.sendText(farmer.getWaPhone(), "en".equals(lang)
                        ? "Please enter a valid 6-digit pincode (e.g. 521001)."
                        : "దయచేసి సరైన 6 అంకెల పిన్‌కోడ్ పంపండి (ఉదా: 521001).");
                    sendPincodePrompt(farmer);
                    return;
                }
                farmer.setPincode(digits);
                if (farmer.getAddress() == null || farmer.getAddress().isBlank()) {
                    farmer.setAddress(farmer.getDraftAddress());
                }
                farmer.setRegState(RegState.REG_DONE);
                farmer.setRegCompleted(true);
                farmerRepository.save(farmer);

                FarmPlot latestPlot = farmPlotRepository.findTopByFarmerIdOrderByIdDesc(farmer.getId())
                    .orElse(null);
                sendSuccessAndMainMenu(farmer, latestPlot);
            }

            case REG_DONE -> {
                farmer.setRegCompleted(true);
                farmerRepository.save(farmer);
            }
        }
    }

    private void sendNamePrompt(Farmer farmer) {
        String text = "en".equals(farmer.getPreferredLang())
            ? "Welcome to Oil Palm Mitra! 🔴 * What is your full name?"
            : "ఆయిల్ పామ్ మిత్రకు స్వాగతం! 🔴 * మీ పూర్తి పేరు ఏమిటి?";
        whatsAppClient.sendText(farmer.getWaPhone(), text);
    }

    private void sendFarmPrompt(Farmer farmer) {
        String text = "en".equals(farmer.getPreferredLang())
            ? "🔴 * Enter your farm/plot name or village."
            : "🔴 * మీ తోట/ప్లాట్ పేరు లేదా ఊరు పంపండి.";
        whatsAppClient.sendText(farmer.getWaPhone(), text);
    }

    private void sendPlantsPrompt(Farmer farmer) {
        String text = "en".equals(farmer.getPreferredLang())
            ? "🔴 * How many oil palm plants do you have?"
            : "🔴 * మీ తోటలో ఎన్ని ఆయిల్ పామ్ చెట్లు ఉన్నాయి?";
        whatsAppClient.sendText(farmer.getWaPhone(), text);
    }

    private void sendPlantedOnPrompt(Farmer farmer) {
        String text = "en".equals(farmer.getPreferredLang())
            ? "🔴 * When were they planted? (MM/YYYY, e.g. 07/2023)"
            : "🔴 * చెట్లు ఎప్పుడు నాటారు? (MM/YYYY, ఉదా: 07/2023)";
        whatsAppClient.sendText(farmer.getWaPhone(), text);
    }

    private void sendAddressPrompt(Farmer farmer) {
        String text = "en".equals(farmer.getPreferredLang())
            ? "🔴 * Enter your village/street address."
            : "🔴 * మీ గ్రామం/వీధి చిరునామా పంపండి.";
        whatsAppClient.sendText(farmer.getWaPhone(), text);
    }

    private void sendPincodePrompt(Farmer farmer) {
        String text = "en".equals(farmer.getPreferredLang())
            ? "🔴 * Enter your 6-digit pincode."
            : "🔴 * మీ 6 అంకెల పిన్‌కోడ్ పంపండి.";
        whatsAppClient.sendText(farmer.getWaPhone(), text);
    }

    private void sendSuccessAndMainMenu(Farmer farmer, FarmPlot plot) {
        String plotName = plot != null ? plot.getPlotName() : farmer.getDraftPlotName();
        int plantCount = plot != null ? plot.getPlantCount() : farmer.getDraftPlantCount();
        String plantedStr = plot != null && plot.getPlantedMonth() != null
            ? plot.getPlantedMonth().format(MM_YYYY)
            : "-";
        String msg = "en".equals(farmer.getPreferredLang())
            ? "Registration successful! Saved: %s, %s, %d plants, planted %s, pincode %s. Sending your main menu now."
                .formatted(farmer.getFullName(), plotName, plantCount, plantedStr, farmer.getPincode())
            : "నమోదు పూర్తయింది! సేవ్ చేసినవి: %s, %s, %d చెట్లు, నాటిన తేదీ %s, పిన్‌కోడ్ %s. ఇప్పుడు ప్రధాన మెనూ చూపిస్తున్నాము."
                .formatted(farmer.getFullName(), plotName, plantCount, plantedStr, farmer.getPincode());
        whatsAppClient.sendText(farmer.getWaPhone(), msg);
        whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(farmer.getWaPhone(), farmer.getPreferredLang()));
    }

    private LocalDate parsePlantedMonth(String input) {
        try {
            return YearMonth.parse(input.trim(), MM_YYYY).atDay(1);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDate.parse(input.trim());
            } catch (DateTimeParseException ex) {
                return null;
            }
        }
    }

    private String normalizeLang(String lang) {
        return "en".equalsIgnoreCase(lang) ? "en" : "te";
    }
}
