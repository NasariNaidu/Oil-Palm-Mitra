package com.farm.oilpalm.controller;


import com.farm.oilpalm.repository.FieldObservationRepository;
import com.farm.oilpalm.service.FarmLedgerService;
import com.farm.oilpalm.service.TableImageService;
import com.farm.oilpalm.service.WhatsAppClient;
import com.farm.oilpalm.service.WhatsAppClient.ButtonOption;
import com.farm.oilpalm.service.WhatsAppMenuBuilder;
import com.farm.oilpalm.onboarding.Farmer;
import com.farm.oilpalm.onboarding.Farmer;
import com.farm.oilpalm.onboarding.FarmerRepository;
import com.farm.oilpalm.onboarding.FarmPlot;
import com.farm.oilpalm.onboarding.FarmPlotRepository;
import com.farm.oilpalm.onboarding.InboundMessage;
import com.farm.oilpalm.onboarding.RegistrationService;
import com.farm.oilpalm.service.MessageService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Collections;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/webhook/whatsapp")
public class WhatsAppWebhookController {
    @org.springframework.beans.factory.annotation.Autowired
    private FieldObservationRepository fieldObservationRepository;

    private final java.util.Map<String, HarvestDraft> harvestDrafts = new java.util.concurrent.ConcurrentHashMap<>();

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookController.class);
    private static final Long DEFAULT_FARM_ID = 1L;
    private static final long STALE_DAYS_THRESHOLD = 90L;

    private record DraftSession(
        String step,
        String pendingFertilizer,
        String selectedFertilizer,
        double ratePerUnit,
        double qty,
        String unit,
        LocalDate entryDate,
        boolean dateIsStale
    ) {}

    @Value("${whatsapp.verify-token:oilpalm_secret_token}")
    private String verifyToken;

    private final WhatsAppClient whatsAppClient;
    private final WhatsAppMenuBuilder menuBuilder;
    private final MessageService messageService;
    private final TableImageService tableImageService;
    private final FarmLedgerService farmLedgerService;
    private final JdbcTemplate jdbcTemplate;
    private final FarmerRepository farmerRepository;
    private final FarmPlotRepository farmPlotRepository;
    private final RegistrationService registrationService;
    private final Map<String, Boolean> seenMessageIds = Collections.synchronizedMap(
            new LinkedHashMap<>(1024, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > 10000;
                }
            });

    public WhatsAppWebhookController(
            WhatsAppClient whatsAppClient,
            WhatsAppMenuBuilder menuBuilder,
            TableImageService tableImageService,
            FarmLedgerService farmLedgerService,
            JdbcTemplate jdbcTemplate,
            MessageService messageService,
            FarmerRepository farmerRepository,
            FarmPlotRepository farmPlotRepository,
            RegistrationService registrationService) {
        this.whatsAppClient = whatsAppClient;
        this.menuBuilder = menuBuilder;
        this.messageService = messageService;
        this.tableImageService = tableImageService;
        this.farmLedgerService = farmLedgerService;
        this.jdbcTemplate = jdbcTemplate;
        this.farmerRepository = farmerRepository;
        this.farmPlotRepository = farmPlotRepository;
        this.registrationService = registrationService;
    }

    @GetMapping
    public ResponseEntity<String> verifyWebhook(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {
        if ("subscribe".equals(mode) && verifyToken.equals(token)) {
            return ResponseEntity.ok(challenge);
        }
        return ResponseEntity.status(403).body("Forbidden");
    }

    @PostMapping
    public ResponseEntity<String> receiveMessage(@RequestBody JsonNode payload) {
        try {
            JsonNode messages = payload.path("entry").path(0).path("changes").path(0).path("value").path("messages");
            if (!messages.isArray() || messages.isEmpty()) {
                return ResponseEntity.ok("EVENT_RECEIVED");
            }
            JsonNode msg = messages.get(0);
            String regFrom = msg.path("from").asText("");
            String regMsgId = msg.path("id").asText("");
            String regType = msg.path("type").asText("");
            String text = "";
            String buttonId = null;
            if ("text".equals(regType)) {
                text = msg.path("text").path("body").asText("").trim();
            } else if ("interactive".equals(regType)) {
                JsonNode interactive = msg.path("interactive");
                String iType = interactive.path("type").asText("");
                if ("button_reply".equals(iType)) {
                    buttonId = interactive.path("button_reply").path("id").asText(null);
                    text = interactive.path("button_reply").path("title").asText("");
                } else if ("list_reply".equals(iType)) {
                    text = interactive.path("list_reply").path("id").asText("");
                }
            }
            if (!regMsgId.isBlank() && seenMessageIds.putIfAbsent(regMsgId, Boolean.TRUE) != null) {
                return ResponseEntity.ok("EVENT_RECEIVED");
            }
            if (!regFrom.isBlank()) {
                String lang = getLang(regFrom);
                var existingFarmer = farmerRepository.findByWaPhone(regFrom);
                if (existingFarmer.isEmpty()) {
                    registrationService.createDraftFarmer(regFrom, lang);
                    return ResponseEntity.ok("EVENT_RECEIVED");
                }
                Farmer farmer = existingFarmer.get();
                if (!farmer.isRegCompleted()) {
                    registrationService.handleOnboardingStep(
                        farmer,
                        new InboundMessage(regMsgId, regFrom, text, buttonId, lang)
                    );
                    return ResponseEntity.ok("EVENT_RECEIVED");
                }
            }
            String from = msg.path("from").asText();
            String type = msg.path("type").asText();

            if ("interactive".equals(type)) {
                JsonNode interactive = msg.path("interactive");
                String iType = interactive.path("type").asText();
                if ("list_reply".equals(iType)) {
                    clearSession(from);
            harvestDrafts.remove(from);
                    handleSelection(from, interactive.path("list_reply").path("id").asText());
                } else if ("button_reply".equals(iType)) {
                    handleButtonReply(from, interactive.path("button_reply").path("id").asText());
                }
            } else if ("text".equals(type)) {
                handleText(from, msg.path("text").path("body").asText("").trim());
            }
        } catch (Exception e) {
            log.error("Error handling WhatsApp webhook", e);
        }
        return ResponseEntity.ok("EVENT_RECEIVED");
    }

    private void handleButtonReply(String from, String id) throws Exception {
        DraftSession s = loadSession(from);
        switch (id) {
            case "HARVEST_RATE_SKIP" -> {
                var d = harvestDrafts.get(from);
                if (d != null) {
                    var updated = d.withRate(0.0).withStep("AWAIT_DATE");
                    harvestDrafts.put(from, updated);
                    sendHarvestDateButtons(from, updated);
                }
            }
            case "HARVEST_DATE_TODAY" -> {
                var d = harvestDrafts.get(from);
                if (d != null) sendHarvestConfirmPrompt(from, d.withDate(java.time.LocalDate.now().toString()));
            }
            case "HARVEST_DATE_YESTERDAY" -> {
                var d = harvestDrafts.get(from);
                if (d != null) sendHarvestConfirmPrompt(from, d.withDate(java.time.LocalDate.now().minusDays(1).toString()));
            }
            case "HARVEST_CONFIRM_SAVE" -> {
                var d = harvestDrafts.get(from);
                if (d != null) finalizeHarvestDraft(from, d);
            }
            case "HARVEST_CONFIRM_RESTART" -> startHarvestLog(from);
            case "HARVEST_CANCEL" -> { harvestDrafts.remove(from); clearSession(from); sendCancelledAndMenu(from, tr(from, msg(from, "msg.harvest.cancelled"), "❌ కోత నమోదు రద్దు చేయబడింది.")); }
            case "DRAFT_TYPO_YES" -> {
                if (s != null && s.pendingFertilizer() != null) {
                    DraftSession next = new DraftSession(
                        "AWAIT_QTY", null, s.pendingFertilizer(), s.ratePerUnit(), 0, "BAG", null, false
                    );
                    saveSession(from, next);
                    whatsAppClient.sendText(from,
                        "✅ Confirmed: *" + next.selectedFertilizer() + "*\n"
                        + msg(from, "msg.fert.q.qty"));
                }
            }
            case "DRAFT_TYPO_LIST" -> startFertilizerForm(from);
            case "DATE_TODAY" -> applyResolvedDate(from, s, LocalDate.now(), false);
            case "DATE_YESTERDAY" -> applyResolvedDate(from, s, LocalDate.now().minusDays(1), false);
            case "DATE_KEEP_STALE" -> {
                if (s != null) {
                    applyResolvedDate(from, s, s.entryDate() != null ? s.entryDate() : LocalDate.now(), true);
                }
            }
            case "DATE_REENTER" -> {
                if (s != null) {
                    saveSession(from, new DraftSession(
                        "AWAIT_DATE", null, s.selectedFertilizer(), s.ratePerUnit(),
                        s.qty(), s.unit(), null, false
                    ));
                    sendDatePrompt(from);
                }
            }
            case "DRAFT_SAVE" -> {
                if (s != null && s.selectedFertilizer() != null) {
                    persistFertilizerLog(from, s);
                }
            }
            case "DRAFT_EDIT_QTY" -> {
                if (s != null) {
                    saveSession(from, new DraftSession(
                        "AWAIT_QTY", null, s.selectedFertilizer(), s.ratePerUnit(), 0, s.unit(), s.entryDate(), s.dateIsStale()
                    ));
                    whatsAppClient.sendText(from, msg(from, "msg.fert.q.qty.update"));
                }
            }
            case "DRAFT_CANCEL" -> cancelFertilizerFlow(from);
            case "WATER_LOG_NEW" -> {
                setWaterStep(from, "AWAIT_DATE");
                sendWaterDatePrompt(from);
            }
            case "WATER_DATE_TODAY" -> {
                setPendingWaterDate(from, LocalDate.now(), false);
                setWaterStep(from, "AWAIT_HOURS");
                promptWaterHours(from, LocalDate.now(), false);
            }
            case "WATER_DATE_YESTERDAY" -> {
                setPendingWaterDate(from, LocalDate.now().minusDays(1), false);
                setWaterStep(from, "AWAIT_HOURS");
                promptWaterHours(from, LocalDate.now().minusDays(1), false);
            }
            case "WATER_HOURS_2" -> sendWaterConfirmPrompt(from, 2.0);
            case "WATER_HOURS_4" -> sendWaterConfirmPrompt(from, 4.0);
            case "WATER_HOURS_6" -> sendWaterConfirmPrompt(from, 6.0);
            case "WATER_EDIT_HOURS" -> {
                setWaterStep(from, "AWAIT_HOURS");
                LocalDate d = pendingWaterDates.getOrDefault(from, LocalDate.now());
                boolean st = pendingWaterStale.getOrDefault(from, false);
                promptWaterHours(from, d, st);
            }
            case "WATER_CONFIRM_SAVE" -> {
                double hrs = pendingWaterHours.getOrDefault(from, 0.0);
                saveWaterWithHours(from, hrs);
                pendingWaterHours.remove(from);
                waterDraftStep.remove(from);
                whatsAppClient.sendText(from, tr(from, msg(from, "msg.water.saved"), "✅ నీటిపారుదల నమోదు సేవ్ చేయబడింది."));
            }
            case "WATER_VIEW_FULL_TABLE" -> sendIrrigationTablePng(from);
            case "LANG_MENU" -> sendLanguagePrompt(from);
            case "LANG_EN" -> { setLang(from, "en"); persistPreferredLang(from, "en"); whatsAppClient.sendText(from, msg(from, "msg.lang.set.en")); whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from, getLang(from))); }
            case "PNL_SUMMARY" -> { sendSeasonalPnlSummaryPng(from); }
            case "PNL_30D" -> { var t = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")); sendSeasonalPnlSummaryPng(from, t.minusDays(30), t, "30D"); }
            case "PNL_60D" -> { var t = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")); sendSeasonalPnlSummaryPng(from, t.minusDays(60), t, "60D"); }
            case "PNL_90D" -> { var t = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")); sendSeasonalPnlSummaryPng(from, t.minusDays(90), t, "90D"); }
            case "PNL_RANGE" -> { pendingPnlRange.put(from, Boolean.TRUE); whatsAppClient.sendText(from, tr(from, "📅 Send date range as YYYY-MM-DD to YYYY-MM-DD (e.g. 2026-07-01 to 2026-12-31).", "📅 తేదీ పరిధిని YYYY-MM-DD to YYYY-MM-DD రూపంలో పంపండి (ఉదా: 2026-07-01 to 2026-12-31).")); }
            case "LANG_TE" -> { setLang(from, "te"); persistPreferredLang(from, "te"); whatsAppClient.sendText(from, "\u0c2d\u0c3e\u0c37 \u0c24\u0c46\u0c32\u0c41\u0c17\u0c41\u0c17\u0c3e \u0c2e\u0c3e\u0c30\u0c4d\u0c1a\u0c2c\u0c21\u0c3f\u0c02\u0c26\u0c3f."); whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from, getLang(from))); }
            case "WATER_CANCEL" -> { clearSession(from); waterDraftStep.remove(from); pendingWaterHours.remove(from); sendCancelledAndMenu(from, tr(from, msg(from, "msg.water.cancelled"), "❌ నీటిపారుదల నమోదు రద్దు చేయబడింది.")); }
            case "WATER_SKIP" -> sendWaterConfirmPrompt(from, 0.0);
            default -> handleSelection(from, id);
        }
    }

    private void handleText(String from, String text) {
        if (Boolean.TRUE.equals(pendingPnlRange.get(from)) && text != null) {
            String trimmed = text.trim();
            java.util.regex.Matcher mIso = java.util.regex.Pattern
                .compile("(\\d{4}-\\d{2}-\\d{2})\\s*(?:to|\\.\\.|~|–|—|,)\\s*(\\d{4}-\\d{2}-\\d{2})")
                .matcher(trimmed);
            java.util.regex.Matcher mDMY = java.util.regex.Pattern
                .compile("(\\d{2}/\\d{2}/\\d{4})\\s*(?:to|\\.\\.|~|–|—|,|-)\\s*(\\d{2}/\\d{2}/\\d{4})")
                .matcher(trimmed);
            java.time.LocalDate d1 = null, d2 = null;
            if (mIso.find()) {
                d1 = java.time.LocalDate.parse(mIso.group(1));
                d2 = java.time.LocalDate.parse(mIso.group(2));
            } else if (mDMY.find()) {
                var fmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
                d1 = java.time.LocalDate.parse(mDMY.group(1), fmt);
                d2 = java.time.LocalDate.parse(mDMY.group(2), fmt);
            }
            if (d1 != null && d2 != null) {
                pendingPnlRange.remove(from);
                if (d2.isBefore(d1)) { var tmp = d1; d1 = d2; d2 = tmp; }
                sendSeasonalPnlSummaryPng(from, d1, d2, d1 + ".." + d2);
                return;
            }
        }
        String lower = text.toLowerCase();
        if (lower.equals("lang") || lower.equals("language") || lower.equals("\u0c2d\u0c3e\u0c37")) { sendLanguagePrompt(from); return; }
        if (lower.equals("hi") || lower.equals("hello") || lower.equals("start")) { sendLanguagePrompt(from); return; }
        if (lower.equals("menu")) { whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from, getLang(from))); return; }
        if (lower.equals("cancel") || lower.equals("reset")) {
            clearSession(from);
            sprayDrafts.remove(from);
            harvestDrafts.remove(from);
            whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from, getLang(from)));
            return;
        }

        if (handleSprayDraftText(from, text)) return;
        if (handleHarvestDraftText(from, text)) return;
        if (handleWaterTextInput(from, text)) {
            return;
        }

        DraftSession session = loadSession(from);
        if (session != null) {
            handleGuidedFertilizerStep(from, session, text);
            return;
        }

        if (lower.equals("hi") || lower.equals("hello") || lower.equals("menu")
                || lower.equals("status") || text.contains("నమస్కారం")) {
            whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from, getLang(from)));
            return;
        }
        if (text.contains("తోట లెక్క")) {
            whatsAppClient.sendText(from, farmLedgerService.buildFarmSummary(DEFAULT_FARM_ID));
            return;
        }
        if (lower.startsWith("log ")) {
            handleFastFertilizerLog(from, text.substring(4).trim());
            return;
        }
        if (lower.startsWith("water")) {
            handleManualWaterLog(from, text.replaceFirst("(?i)^water\\s*", "").trim());
            return;
        }
        whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from, getLang(from)));
    }

    private void handleSelection(String from, String id) throws Exception {
        switch (id) {
            case "VIEW_CHART" -> whatsAppClient.sendText(from, farmLedgerService.buildFarmSummary(DEFAULT_FARM_ID));

            case "MENU_FERTILIZER" -> {
                LocalDate lastMgSo4 = LocalDate.of(2026, 12, 16);
                LocalDate nextDue = lastMgSo4.plusDays(20);
                long daysLeft = ChronoUnit.DAYS.between(LocalDate.now(), nextDue);
                String card = tr(from, "🌱 *Fertilizer Status*\n", "🌱 *ఎరువుల స్థితి*\n")
                    + "• *Last Applied:* 16 Dec 2026 — Magnesium (MgSO4) (2 bags = 476g/plant)\n"
                    + "• *Next Due:* 05 Jan 2027 — 3 bags Potash (MOP) + 2.5 bags Urea (Urea) + 3.5 kg Potassium Humate\n"
                    + "• *Status:* " + (daysLeft > 0 ? "Upcoming in " + daysLeft + " days" : "Due now!");
                whatsAppClient.sendRawPayload(
                    buildHarvestButtons(
                    from,
                    card,
                    java.util.List.of(
                        java.util.Map.of("id", "LOG_FERTILIZER", "title", tr(from, "Log New Entry", "కొత్త నమోదు")),
                        java.util.Map.of("id", "TABLE_EXPENSE", "title", msg(from, "btn.fert.history"))
                    )
                ));
            }

            case "MENU_IRRIGATION" -> {
                String card = tr(from, "💧 *Watering Schedule*\n", "💧 *నీటిపారుదల షెడ్యూల్*\n")
                    + "• *Soil:* Black Soil (Basin/Flood)\n"
                    + "• *Farm:* 2.65 acres (210 trees), Ampapuram\n"
                    + "• *Tip:* Morning cycle recommended";
                whatsAppClient.sendRawPayload(
                    buildHarvestButtons(
                    from,
                    card,
                    java.util.List.of(
                        java.util.Map.of("id", "LOG_IRRIGATION", "title", tr(from, "Log New Entry", "కొత్త నమోదు")),
                        java.util.Map.of("id", "TABLE_IRRIGATION", "title", msg(from, "btn.water.history"))
                    )
                ));
            }

            case "MENU_SPRAY" -> sendSprayCategoryButtons(from);

            case "MENU_EXPENSE", "TABLE_EXPENSE" -> {
                Map<String, Double> rates = loadRates();
                double sspCost = 9 * rates.getOrDefault("Super (SSP)", 450.0);
                double boronCost = 15 * rates.getOrDefault("Boron (Boron)", 220.0);
                double mgCost = 2 * rates.getOrDefault("Magnesium (MgSO4)", 1200.0);
                double nextMopCost = 3 * rates.getOrDefault("Potash (MOP)", 1700.0);
                double nextUreaCost = 2.5 * rates.getOrDefault("Urea (Urea)", 266.5);
                double nextHumateCost = 3.5 * rates.getOrDefault("Potassium Humate (Humic)", 350.0);
                double totalCost = sspCost + boronCost + mgCost + nextMopCost + nextUreaCost + nextHumateCost;

                List<List<String>> rows = new ArrayList<>();
                rows.add(List.of("Complete", "Super (SSP)", "9 bags", String.format("Rs. %.0f", sspCost)));
                rows.add(List.of("Complete", "Boron (Boron)", "15 kg", String.format("Rs. %.0f", boronCost)));
                rows.add(List.of("16 Dec 2026", "Magnesium (MgSO4)", "2 bags", String.format("Rs. %.0f", mgCost)));
                rows.add(List.of("05 Jan 2027", "Potash (MOP)", "3 bags", String.format("Rs. %.0f", nextMopCost)));
                rows.add(List.of("05 Jan 2027", "Urea (Urea)", "2.5 bags", String.format("Rs. %.0f", nextUreaCost)));
                rows.add(List.of("05 Jan 2027", "Potassium Humate", "3.5 kg", String.format("Rs. %.0f", nextHumateCost)));
                double sprayTotal = 0.0;
                try {
                    var sprayCostRows = jdbcTemplate.queryForList(
                        "SELECT COALESCE(TO_CHAR(applied_date, 'DD Mon YYYY'), '-') AS d, "
                            + "COALESCE(chemical_name, 'Spray') AS item, "
                            + "COALESCE(dose, '-') AS qty, "
                            + "COALESCE(cost_inr, 0) AS cost_inr "
                            + "FROM spray_logs ORDER BY applied_date DESC, id DESC LIMIT 5"
                    );
                    for (var sr : sprayCostRows) {
                        double c = ((Number) sr.get("cost_inr")).doubleValue();
                        sprayTotal += c;
                        rows.add(List.of(
                            String.valueOf(sr.get("d")),
                            "Spray: " + sr.get("item"),
                            String.valueOf(sr.get("qty")),
                            String.format("Rs. %.0f", c)
                        ));
                    }
                } catch (Exception ex) {
                    log.warn("expense ledger spray_logs query fallback: {}", ex.getMessage());
                }
                totalCost += sprayTotal;
                rows.add(List.of("TOTAL", "All Splits + Spray", "-", String.format("Rs. %.0f", totalCost)));

                boolean isTe = "te".equalsIgnoreCase(getLang(from));
                byte[] png = tableImageService.renderTablePng(
                    formatPlotTitle(isTe ? "ఎరువుల చరిత్ర" : "Fertilizer History", from),
                    isTe ? List.of("తేదీ", "ఎరువు", "పరిమాణం", "ఖర్చు (రూ.)") : List.of("Date", "Fertilizer", "Qty", "Cost (Rs.)"),
                    localizeRowsTe(rows, isTe),
                    new int[]{130, 210, 110, 120}
                );
                whatsAppClient.uploadAndSendPng(from, png, "expense_ledger.png", "💰 Fertilizer Expense Ledger (Rate Card Calc)");
            }

            case "MENU_PNL_SUMMARY" -> sendSeasonalPnlSummaryPng(from);
            case "MENU_HARVEST" -> {
                var obsList = fieldObservationRepository.findByFarmIdOrderByObservedDateDesc(DEFAULT_FARM_ID);
                var harvestObs = obsList.stream()
                    .filter(o -> "HARVEST".equalsIgnoreCase(o.getObservationType()) && o.getHarvestTons() != null)
                    .limit(15)
                    .toList();

                double totalTons = 0.0;
                double totalRev = 0.0;
                List<List<String>> rows = new java.util.ArrayList<>();

                for (var o : harvestObs) {
                    double tons = o.getHarvestTons();
                    double rate = 0.0;
                    if (o.getRawInput() != null && o.getRawInput().startsWith("rate=")) {
                        try {
                            rate = Double.parseDouble(o.getRawInput().substring(5).split(",")[0].trim());
                        } catch (Exception ignored) {
                            rate = 0.0;
                        }
                    }
                    double rev = tons * rate;
                    totalTons += tons;
                    totalRev += rev;
                    rows.add(List.of(
                        String.valueOf(o.getObservedDate()),
                        String.format(java.util.Locale.US, "%.2f", tons),
                        rate > 0 ? String.format(java.util.Locale.US, "%.0f", rate) : "-",
                        rev > 0 ? String.format(java.util.Locale.US, "%.0f", rev) : "-"
                    ));
                }

                if (rows.isEmpty()) {
                    rows.add(List.of("-", "No entries", "-", "-"));
                } else {
                    rows.add(List.of(
                        "TOTAL",
                        String.format(java.util.Locale.US, "%.2f", totalTons),
                        "-",
                        totalRev > 0 ? String.format(java.util.Locale.US, "%.0f", totalRev) : "-"
                    ));
                }

                boolean isTe = "te".equalsIgnoreCase(getLang(from));
                byte[] png = tableImageService.renderTablePng(
                    isTe ? "దిగుబడి ఆదాయం & సారాంశం" : "Harvest Revenue & Summary",
                    isTe ? List.of("తేదీ", "బరువు (ట)", "ధర/ట", "ఆదాయం (రూ.)") : List.of("Date", "Weight (T)", "Rate/T", "Revenue (Rs.)"),
                    localizeRowsTe(rows, isTe),
                    new int[]{140, 120, 120, 160},
                    new java.awt.Color(27, 94, 32), new java.awt.Color(220, 237, 200), new java.awt.Color(241, 248, 233)
                );
                whatsAppClient.uploadAndSendPng(from, png, "harvest_revenue.png", "🌴 Harvest Revenue & Summary");
            }

            
            case "MENU_HARVEST_TRACKER" -> whatsAppClient.sendRawPayload(buildHarvestButtons(
                from,
                "🌴 *Harvest Tracker*\nChoose an action:",
                java.util.List.of(
                    java.util.Map.of("id", "TABLE_HARVEST", "title", msg(from, "btn.harvest.history")),
                    java.util.Map.of("id", "LOG_HARVEST", "title", tr(from, "Log New Entry", "కొత్త నమోదు"))
                )
            ));
            case "LOG_HARVEST" -> startHarvestLog(from);
            case "TABLE_HARVEST" -> sendHarvestHistoryPng(from);case "FERT_CANCEL" -> cancelFertilizerFlow(from); case "LOG_FERTILIZER" -> startFertilizerForm(from);

            case "TABLE_IRRIGATION" -> sendIrrigationTablePng(from);
            case "TABLE_SPRAY" -> sendSprayTablePng(from);
            case "TABLE_ALL" -> sendAllLogsTablePng(from);
            case "SPRAY_EXPENSE_SKIP" -> { var d = sprayDrafts.get(from); if (d != null) { var updated = d.withExpense(0.0).withStep("AWAIT_DATE"); sprayDrafts.put(from, updated); sendSprayDateButtons(from, updated.category(), updated.product(), updated.dosage()); } }
            case "SPRAY_DATE_TODAY" -> { var d = sprayDrafts.get(from); if (d != null) sendSprayConfirmPrompt(from, d.withDate(java.time.LocalDate.now().toString())); }
            case "SPRAY_DATE_YESTERDAY" -> { var d = sprayDrafts.get(from); if (d != null) sendSprayConfirmPrompt(from, d.withDate(java.time.LocalDate.now().minusDays(1).toString())); }
            case "SPRAY_CONFIRM_SAVE" -> { var d = sprayDrafts.get(from); if (d != null) finalizeSprayDraft(from, d); }
            case "SPRAY_CONFIRM_RESTART" -> { var d = sprayDrafts.get(from); if (d != null) startSprayCategoryLog(from, d.category()); else sendSprayCategoryButtons(from); }
            case "SPRAY_CANCEL" -> { sprayDrafts.remove(from); clearSession(from); sendCancelledAndMenu(from, msg(from, "msg.spray.cancelled")); }
            case "SPRAY_MORE_CATS" -> sendSprayMoreCategoryButtons(from);
            case "SPRAY_CAT_INSECTICIDE" -> startSprayCategoryLog(from, "INSECTICIDE");
            case "SPRAY_CAT_FUNGICIDE" -> startSprayCategoryLog(from, "FUNGICIDE");
            case "SPRAY_CAT_HERBICIDE" -> startSprayCategoryLog(from, "HERBICIDE");
            case "SPRAY_CAT_FOLIAR" -> startSprayCategoryLog(from, "FOLIAR_MICRO");
            case "SPRAY_CAT_ADJUVANT" -> startSprayCategoryLog(from, "ADJUVANT");
            case "LOG_IRRIGATION" -> {
                setWaterStep(from, "AWAIT_DATE");
                sendWaterDatePrompt(from);
            }

            case "DONE_IRRIGATION" -> {
                LocalDate next = farmLedgerService.logIrrigation(DEFAULT_FARM_ID, LocalDate.now(), "MANUAL", 0.0);
                whatsAppClient.sendText(from, "✅ Irrigation logged for today. Next recommended: " + next);
            }

            case "DONE_FERTILIZER" -> {
                String reply = farmLedgerService.handleQuickButton(DEFAULT_FARM_ID, id);
                whatsAppClient.sendText(from, reply != null && !reply.isBlank() ? reply : "✅ Fertilizer marked done today!");
            }

            default -> whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from, getLang(from)));
        }
    }

    private final java.util.Map<String, String> userLangs = new java.util.concurrent.ConcurrentHashMap<>();
    private boolean hasSavedLang(String phone) {
        if (userLangs.containsKey(phone)) return true;
        try {
            Integer c = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM whatsapp_user_prefs WHERE phone_number = ?", Integer.class, phone);
            return c != null && c > 0;
        } catch (Exception e) {
            return false;
        }
    }
    private String msg(String from, String key, Object... args) {
        return messageService.get(getLang(from), key, args);
    }

    private String tr(String from, String en, String te) {
        return "te".equalsIgnoreCase(getLang(from)) ? te : en;
    }

    private String getLang(String phone) {
        String c = userLangs.get(phone);
        if (c != null) return c;
        try {
            String d = jdbcTemplate.queryForObject("SELECT lang FROM whatsapp_user_prefs WHERE phone_number = ?", String.class, phone);
            String v = "te".equalsIgnoreCase(d) ? "te" : "en";
            userLangs.put(phone, v);
            return v;
        } catch (Exception e) { return "en"; }
    }
    private void setLang(String phone, String lang) {
        String v = "te".equalsIgnoreCase(lang) ? "te" : "en";
        userLangs.put(phone, v);
        try {
            jdbcTemplate.update("INSERT INTO whatsapp_user_prefs (phone_number, lang, updated_at) VALUES (?, ?, NOW()) ON CONFLICT (phone_number) DO UPDATE SET lang = EXCLUDED.lang, updated_at = NOW()", phone, v);
        } catch (Exception ignored) {}
    }
    private void sendLanguagePrompt(String from) {
        whatsAppClient.sendInteractiveButtons(from, "Oil Palm Mitra - Choose language / \u0c24\u0c46\u0c32\u0c41\u0c17\u0c41:", List.of(new ButtonOption("LANG_EN", "English"), new ButtonOption("LANG_TE", "\u0c24\u0c46\u0c32\u0c41\u0c17\u0c41")));
    }

    private void sendSavedAndMenu(String from, String message) {
        whatsAppClient.sendText(from, message);
        whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from, getLang(from)));
    }

    private void sendCancelledAndMenu(String from, String message) {
        whatsAppClient.sendText(from, message);
        whatsAppClient.sendRawPayload(menuBuilder.buildMainMenuList(from, getLang(from)));
    }

    private void cancelFertilizerFlow(String from) {
        clearSession(from);
        sprayDrafts.remove(from);
        harvestDrafts.remove(from);
        sendCancelledAndMenu(from, tr(from, msg(from, "msg.fert.cancelled"), "❌ ఎరువుల నమోదు రద్దు చేయబడింది."));
    }

    private void startFertilizerForm(String from) {
        saveSession(from, new DraftSession("AWAIT_FERTILIZER", null, null, 0, 0, "BAG", null, false));
        var cards = jdbcTemplate.queryForList(
            "SELECT display_name, society_rate_inr FROM fertilizer_rate_card ORDER BY id"
        );
        StringBuilder sb = new StringBuilder(msg(from, "msg.fert.q1"));
        for (var r : cards) {
            sb.append("• ").append(r.get("display_name"))
              .append(" (Rs. ").append(r.get("society_rate_inr")).append(")\n");
        }
        sb.append("\nReply with name or alias (e.g. `Potash`, `Super`, `పొటాష్`), or `CANCEL`.");
        whatsAppClient.sendRawPayload(buildHarvestButtons(
            from,
            sb.toString(),
            java.util.List.of(
                java.util.Map.of("id", "FERT_CANCEL", "title", "Cancel")
            )
        ));
    }

    private void sendFertPromptWithCancel(String from, String text) {
        whatsAppClient.sendRawPayload(buildHarvestButtons(
            from,
            text,
            java.util.List.of(java.util.Map.of("id", "FERT_CANCEL", "title", "Cancel"))
        ));
    }

    private void handleGuidedFertilizerStep(String from, DraftSession s, String text) {
        switch (s.step()) {
            case "AWAIT_FERTILIZER" -> {
                MatchResult match = matchFertilizer(text);
                if (match.exact()) {
                    saveSession(from, new DraftSession("AWAIT_QTY", null, match.displayName(), match.rate(), 0, "BAG", null, false));
                    sendFertPromptWithCancel(from,
                        "✅ Selected: *" + match.displayName() + "* (Rs. " + Math.round(match.rate()) + "/unit)\n"
                        + msg(from, "msg.fert.q.qty"));
                } else if (match.displayName() != null) {
                    saveSession(from, new DraftSession("CONFIRM_FERTILIZER", match.displayName(), null, match.rate(), 0, "BAG", null, false));
                    whatsAppClient.sendInteractiveButtons(
                        from,
                        "🤔 Did you mean *" + match.displayName() + "* (Rs. " + Math.round(match.rate()) + "/unit)?",
                        List.of(
                            new ButtonOption("DRAFT_TYPO_YES", (getLang(from).equalsIgnoreCase("te") ? "అవును, " : "Yes, ") + shortTitle(match.displayName())),
                            new ButtonOption("DRAFT_TYPO_LIST", msg(from, "btn.pick.list")),
                            new ButtonOption("DRAFT_CANCEL", "Cancel")
                        )
                    );
                } else {
                    sendFertPromptWithCancel(from,
                        "⚠️ Couldn't match `" + text + "`. Reply with a supported name (e.g., `Super (SSP)`, `Potash (MOP)`, `Urea (Urea)`, `DAP (DAP)`) or `CANCEL`.");
                }
            }

            case "CONFIRM_FERTILIZER" -> {
                String lower = text.toLowerCase();
                if (lower.equals("yes") || lower.equals("y") || text.contains("అవును")) {
                    saveSession(from, new DraftSession("AWAIT_QTY", null, s.pendingFertilizer(), s.ratePerUnit(), 0, "BAG", null, false));
                    whatsAppClient.sendText(from, msg(from, "msg.fert.q.qty"));
                } else {
                    startFertilizerForm(from);
                }
            }

            case "AWAIT_QTY" -> {
                try {
                    String unit = text.toLowerCase().contains("kg") ? "KG" : "BAG";
                    double qty = Double.parseDouble(text.replaceAll("[^0-9.]", ""));
                    if (qty <= 0) throw new NumberFormatException();
                    saveSession(from, new DraftSession("AWAIT_DATE", null, s.selectedFertilizer(), s.ratePerUnit(), qty, unit, null, false));
                    sendDatePrompt(from);
                } catch (NumberFormatException e) {
                    sendFertPromptWithCancel(from, "⚠️ Please enter a valid number (e.g. `3` or `2.5 kg`).");
                }
            }

            case "AWAIT_DATE" -> {
                LocalDate today = LocalDate.now();
                LocalDate parsed = parseFlexibleDate(text);
                if (parsed != null && parsed.isAfter(today)) {
                    sendFertPromptWithCancel(from, msg(from, "msg.fert.date.future"));
                    return;
                }
                boolean stale = (parsed == null) || ChronoUnit.DAYS.between(parsed, today) > STALE_DAYS_THRESHOLD;
                LocalDate resolved = (parsed != null) ? parsed : today;
                if (stale) {
                    DraftSession staleDraft = new DraftSession(
                        "CONFIRM_STALE_DATE", null, s.selectedFertilizer(), s.ratePerUnit(),
                        s.qty(), s.unit(), resolved, true
                    );
                    saveSession(from, staleDraft);
                    whatsAppClient.sendInteractiveButtons(
                        from,
                        "⚠️ Date *" + (parsed == null ? "missing/unrecognized" : resolved)
                            + "* looks stale or unverified. Save as *" + resolved + "*?",
                        List.of(
                            new ButtonOption("DATE_TODAY", msg(from, "btn.use.today")),
                            new ButtonOption("DATE_KEEP_STALE", msg(from, "btn.keep.date")),
                            new ButtonOption("DATE_REENTER", msg(from, "btn.reenter"))
                        )
                    );
                    return;
                }
                applyResolvedDate(from, s, resolved, false);
            }

            case "CONFIRM_SAVE" -> {
                String lower = text.toLowerCase();
                if (lower.equals("save") || lower.equals("yes") || lower.equals("y")) {
                    persistFertilizerLog(from, s);
                } else {
                    clearSession(from);
                    whatsAppClient.sendText(from, msg(from, "msg.fert.discarded"));
                }
            }
        }
    }

    private void handleFastFertilizerLog(String from, String raw) {
        String[] parts = raw.split(",");
        if (parts.length < 2) {
            startFertilizerForm(from);
            return;
        }
        MatchResult match = matchFertilizer(parts[0].trim());
        if (match.displayName() == null) {
            startFertilizerForm(from);
            return;
        }
        double qty;
        try {
            qty = Double.parseDouble(parts[1].trim().replaceAll("[^0-9.]", ""));
        } catch (NumberFormatException e) {
            whatsAppClient.sendText(from, msg(from, "msg.fert.qty.invalid"));
            return;
        }
        LocalDate today = LocalDate.now();
        LocalDate date = today;
        boolean stale = false;
        if (parts.length >= 3 && !parts[2].trim().isEmpty()) {
            LocalDate parsed = parseFlexibleDate(parts[2].trim());
            if (parsed == null || parsed.isAfter(today)) {
                stale = true;
            } else {
                date = parsed;
                stale = ChronoUnit.DAYS.between(date, today) > STALE_DAYS_THRESHOLD;
            }
        } else {
            stale = true; // No explicit date provided -> flag as default/stale for awareness
        }
        String unit = parts[1].toLowerCase().contains("kg") ? "KG" : "BAG";
        DraftSession ready = new DraftSession("CONFIRM_SAVE", null, match.displayName(), match.rate(), qty, unit, date, stale);
        saveSession(from, ready);
        sendConfirmPrompt(from, ready);
    }

    private void sendConfirmPrompt(String from, DraftSession s) {
        double estCost = s.qty() * s.ratePerUnit();
        String staleNote = s.dateIsStale()
            ? "\n⚠️ *Date Flag:* Missing or older than 90 days (check before saving)."
            : "";
        String body = "*Q4/4: Confirm Entry*\n"
            + "• Fertilizer: *" + s.selectedFertilizer() + "*\n"
            + "• Qty: " + s.qty() + " " + s.unit().toLowerCase() + "\n"
            + "• Date: " + s.entryDate() + "\n"
            + "• Est. Cost: *Rs. " + Math.round(estCost) + "*" + staleNote;

        whatsAppClient.sendInteractiveButtons(
            from,
            body,
            List.of(
                new ButtonOption("DRAFT_SAVE", msg(from, "btn.save")),
                new ButtonOption("DRAFT_EDIT_QTY", msg(from, "btn.edit.qty")),
                new ButtonOption("DRAFT_CANCEL", "Cancel")
            )
        );
    }

    private void persistFertilizerLog(String from, DraftSession s) {
        double estCost = s.qty() * s.ratePerUnit();
        jdbcTemplate.update(
            "INSERT INTO fertilizer_logs (farm_id, fertilizer_name, quantity, unit, applied_date, date_is_stale, estimated_cost, source) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, 'WHATSAPP_FORM')",
            DEFAULT_FARM_ID, s.selectedFertilizer(), s.qty(), s.unit(), Date.valueOf(s.entryDate()), s.dateIsStale(), estCost
        );
        clearSession(from);
        whatsAppClient.sendText(from,
            "✅ *Saved to Fertilizer Log!*\n"
            + s.selectedFertilizer() + " — " + s.qty() + " " + s.unit().toLowerCase()
            + " on " + s.entryDate() + " (Rs. " + Math.round(estCost) + ")"
            + (s.dateIsStale() ? "\n⚠️ Marked as stale/unverified date." : ""));
    }

    private DraftSession loadSession(String phone) {
        var rows = jdbcTemplate.queryForList(
            "SELECT step, pending_fertilizer, selected_fertilizer, rate_per_unit, qty, unit, entry_date, date_is_stale "
            + "FROM whatsapp_draft_sessions WHERE phone_number = ? AND expires_at > NOW()",
            phone
        );
        if (rows.isEmpty()) return null;
        var r = rows.get(0);
        Date d = (Date) r.get("entry_date");
        return new DraftSession(
            String.valueOf(r.get("step")),
            (String) r.get("pending_fertilizer"),
            (String) r.get("selected_fertilizer"),
            ((Number) r.get("rate_per_unit")).doubleValue(),
            ((Number) r.get("qty")).doubleValue(),
            r.get("unit") != null ? String.valueOf(r.get("unit")) : "BAG",
            d != null ? d.toLocalDate() : null,
            Boolean.TRUE.equals(r.get("date_is_stale"))
        );
    }

    private void saveSession(String phone, DraftSession s) {
        jdbcTemplate.update(
            "INSERT INTO whatsapp_draft_sessions "
            + "(phone_number, step, pending_fertilizer, selected_fertilizer, rate_per_unit, qty, unit, entry_date, date_is_stale, expires_at, updated_at) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NOW() + INTERVAL '24 hours', NOW()) "
            + "ON CONFLICT (phone_number) DO UPDATE SET "
            + "step = EXCLUDED.step, pending_fertilizer = EXCLUDED.pending_fertilizer, "
            + "selected_fertilizer = EXCLUDED.selected_fertilizer, rate_per_unit = EXCLUDED.rate_per_unit, "
            + "qty = EXCLUDED.qty, unit = EXCLUDED.unit, entry_date = EXCLUDED.entry_date, "
            + "date_is_stale = EXCLUDED.date_is_stale, expires_at = NOW() + INTERVAL '24 hours', updated_at = NOW()",
            phone, s.step(), s.pendingFertilizer(), s.selectedFertilizer(), s.ratePerUnit(),
            s.qty(), s.unit(), s.entryDate() != null ? Date.valueOf(s.entryDate()) : null, s.dateIsStale()
        );
    }

    private void clearSession(String phone) {
        jdbcTemplate.update("DELETE FROM whatsapp_draft_sessions WHERE phone_number = ?", phone);
    }

    private String shortTitle(String displayName) {
        String s = displayName.split("\\(")[0].trim();
        return s.length() > 14 ? s.substring(0, 14) : s;
    }

    private record MatchResult(boolean exact, String displayName, double rate) {}

    private MatchResult matchFertilizer(String input) {
        String clean = input.trim().toLowerCase();
        String alias = switch (clean) {
            case "పొటాష్", "potash", "mop", "potash (mop)" -> "Potash (MOP)";
            case "సూపర్", "super", "ssp", "super (ssp)" -> "Super (SSP)";
            case "యూరియా", "urea", "urea (urea)" -> "Urea (Urea)";
            case "మెగ్నీషియం", "magnesium", "mgso4", "magnesium (mgso4)" -> "Magnesium (MgSO4)";
            case "బోరాన్", "boron", "boron (boron)" -> "Boron (Boron)";
            case "dap", "dap (dap)" -> "DAP (DAP)";
            case "humate", "humic", "potassium humate", "potassium humate (humic)" -> "Potassium Humate (Humic)";
            case "zinc", "znso4", "zinc (znso4)" -> "Zinc (ZnSO4)";
            default -> null;
        };

        Map<String, Double> rates = loadRates();
        if (alias != null && rates.containsKey(alias)) {
            return new MatchResult(true, alias, rates.get(alias));
        }

        String bestName = null;
        double bestRate = 0.0;
        int bestDist = Integer.MAX_VALUE;
        for (var entry : rates.entrySet()) {
            String name = entry.getKey();
            String lowerName = name.toLowerCase();
            if (lowerName.contains(clean) || clean.contains(lowerName)) {
                return new MatchResult(true, name, entry.getValue());
            }
            String shortPart = lowerName.split("\\(")[0].trim();
            int dist = levenshtein(clean, shortPart);
            if (dist < bestDist) {
                bestDist = dist;
                bestName = name;
                bestRate = entry.getValue();
            }
        }
        if (bestName != null && bestDist <= 3) {
            return new MatchResult(false, bestName, bestRate);
        }
        return new MatchResult(false, null, 0.0);
    }

    private int levenshtein(String a, String b) {
        int[][] dp = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) dp[i][0] = i;
        for (int j = 0; j <= b.length(); j++) dp[0][j] = j;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                dp[i][j] = Math.min(Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + cost);
            }
        }
        return dp[a.length()][b.length()];
    }

            private void promptWaterHours(String from, LocalDate date, boolean stale) {
        // Store pending water date + stale flag in your session map/DB before asking hours
        setPendingWaterDate(from, date, stale);
        whatsAppClient.sendInteractiveButtons(
            from,
            "*Watering Log — Q2/2: How many hours irrigated?*\n"
                + "Date: *" + date + "*" + (stale ? " (stale)" : "") + "\n"
                + "Tap a preset or type hours (e.g. `3.5`).",
            List.of(
                new ButtonOption("WATER_HOURS_2", msg(from, "btn.hours.2")),
                new ButtonOption("WATER_HOURS_4", msg(from, "btn.hours.4")),
                new ButtonOption("WATER_CANCEL", "Cancel")
            )
        );
    }

        private final java.util.Map<String, Double> pendingWaterHours = new java.util.concurrent.ConcurrentHashMap<>();

    private void sendWaterConfirmPrompt(String from, double hours) {
        pendingWaterHours.put(from, hours);
        setWaterStep(from, "CONFIRM_SAVE");
        LocalDate date = pendingWaterDates.getOrDefault(from, LocalDate.now());
        boolean stale = pendingWaterStale.getOrDefault(from, false);
        String summary = "💧 *Confirm Irrigation Entry*\n"
            + "• *Date:* " + date + (stale ? " (stale)" : "") + "\n"
            + "• *Hours:* " + hours + " hrs\n"
            + "• *Method:* MANUAL";
        whatsAppClient.sendInteractiveButtons(
            from,
            summary,
            List.of(
                new ButtonOption("WATER_CONFIRM_SAVE", msg(from, "btn.save")),
                new ButtonOption("WATER_EDIT_HOURS", msg(from, "btn.edit.hours")),
                new ButtonOption("DRAFT_CANCEL", "Cancel")
            )
        );
    }

private void saveWaterWithHours(String from, double hours) {
        LocalDate date = pendingWaterDates.getOrDefault(from, LocalDate.now());
        try {
            LocalDate next = farmLedgerService.logIrrigation(DEFAULT_FARM_ID, date, "MANUAL", hours);
            pendingWaterDates.remove(from);
            pendingWaterStale.remove(from);
            whatsAppClient.sendText(from,
                "✅ Irrigation logged: *" + date + "* (" + hours + " hrs)\n"
                + "• Next recommended: *" + next + "*");
        } catch (Exception e) {
            log.error("Failed to save irrigation log", e);
            whatsAppClient.sendText(from, msg(from, "msg.water.save.error"));
        }
    }
    private void sendIrrigationAndFertilizerTablePng(String from) {
        // Build an HTML table with Irrigation (Date, Hours, Next Due)
        // AND Fertilizer (Date, Fertilizer, Qty, Cost Rs), render to PNG, and upload via WhatsAppClient
        String html = buildIrrigationOnlyHtmlTable(from);
        byte[] png = renderHtmlTableToPng(html);
        whatsAppClient.sendText(from, "💧 Irrigation table PNG renderer is not wired yet; check logs.");
    }

private void sendWaterDatePrompt(String from) {
        LocalDate today = LocalDate.now();
        whatsAppClient.sendInteractiveButtons(
            from,
            msg(from, "msg.water.q1", today.toString(), today.minusDays(1).toString()),
            List.of(
                new ButtonOption("WATER_DATE_TODAY", msg(from, "btn.today")),
                new ButtonOption("WATER_DATE_YESTERDAY", msg(from, "btn.yesterday")),
                new ButtonOption("WATER_CANCEL", "Cancel"),
                new ButtonOption("DRAFT_CANCEL", "Cancel")
            )
        );
    }

    private void sendSprayCategoryMenu(String from) {
        whatsAppClient.sendInteractiveButtons(
            from,
            msg(from, "msg.spray.cat.menu"),
            List.of(
                new ButtonOption("SPRAY_CAT_INSECTICIDE", msg(from, "btn.cat.insecticide")),
                new ButtonOption("SPRAY_MORE_CATS", msg(from, "btn.cat.more")),
                new ButtonOption("SPRAY_CANCEL", "Cancel")
            )
        );
    }

    private void sendSprayMoreCategories(String from) {
        whatsAppClient.sendInteractiveButtons(
            from,
            msg(from, "msg.spray.more.opts")
                + "• *Fungicide* (bud rot, bunch rot)\n"
                + "• *Herbicide* (ring weeding, inter-row)",
            List.of(
                new ButtonOption("SPRAY_CAT_FUNGICIDE", msg(from, "btn.cat.fungicide")),
                new ButtonOption("SPRAY_CAT_HERBICIDE", msg(from, "btn.cat.herbicide")),
                new ButtonOption("SPRAY_CANCEL", "Cancel")
            )
        );
    }

    private void sendSprayDatePrompt(String from, String category) {
        LocalDate today = LocalDate.now();
        whatsAppClient.sendInteractiveButtons(
            from,
            "*" + category + " Spray — Which date was it applied?*\n"
                + "Tap *Today* (" + today + ") or *Yesterday* (" + today.minusDays(1) + "),\n"
                + "or type `16/12/2026`, `16-12-26`, or `2 days ago`.",
            List.of(
                new ButtonOption("SPRAY_DATE_TODAY", msg(from, "btn.today")),
                new ButtonOption("SPRAY_DATE_YESTERDAY", msg(from, "btn.yesterday")),
                new ButtonOption("DRAFT_CANCEL", "Cancel")
            )
        );
    }

private void sendDatePrompt(String from) {
        LocalDate today = LocalDate.now();
        whatsAppClient.sendInteractiveButtons(
            from,
            "*Q3/4: On which date was it applied?*\n"
                + "Tap *Today* (" + today + ") or *Yesterday* (" + today.minusDays(1) + "),\n"
                + "or type an old date like `16/12/2026`, `16-12-26`, or `2 days ago`.",
            List.of(
                new ButtonOption("DATE_TODAY", msg(from, "btn.today")),
                new ButtonOption("DATE_YESTERDAY", msg(from, "btn.yesterday")),
                new ButtonOption("DRAFT_CANCEL", "Cancel")
            )
        );
    }

    private void applyResolvedDate(String from, DraftSession s, LocalDate date, boolean stale) {
        DraftSession ready = new DraftSession(
            "CONFIRM_SAVE", null, s.selectedFertilizer(), s.ratePerUnit(),
            s.qty(), s.unit(), date, stale
        );
        saveSession(from, ready);
        sendConfirmPrompt(from, ready);
    }

    private LocalDate parseFlexibleDate(String raw) {
        String s = raw.trim().toLowerCase();
        LocalDate today = LocalDate.now();
        if (s.equals("today") || s.equals("ఈరోజు")) return today;
        if (s.equals("yesterday") || s.equals("నిన్న")) return today.minusDays(1);
        if (s.matches("\\d+\\s*(days?\\s*ago|రోజుల\\s*క్రితం)")) {
            long days = Long.parseLong(s.replaceAll("\\D+", ""));
            return today.minusDays(days);
        }
        List<DateTimeFormatter> fmts = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("d/M/yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("d-M-yyyy"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("d/M/yy"),
            DateTimeFormatter.ofPattern("d-M-yy")
        );
        for (DateTimeFormatter f : fmts) {
            try {
                return LocalDate.parse(raw.trim(), f);
            } catch (Exception ignored) { }
        }
        return null;
    }

    private Map<String, Double> loadRates() {
        Map<String, Double> rates = new LinkedHashMap<>();
        for (var row : jdbcTemplate.queryForList(
                "SELECT display_name, society_rate_inr FROM fertilizer_rate_card")) {
            Object rateObj = row.get("society_rate_inr");
            if (rateObj instanceof Number num) {
                rates.put(String.valueOf(row.get("display_name")), num.doubleValue());
            }
        }
        return rates;
    }

    private void handleManualWaterLog(String from, String raw) {
        LocalDate date = LocalDate.now();
        if (!raw.isEmpty() && raw.contains(",")) {
            String[] parts = raw.split(",");
            if (parts.length >= 2) {
                LocalDate parsed = parseFlexibleDate(parts[1]);
                if (parsed != null && !parsed.isAfter(LocalDate.now())) {
                    date = parsed;
                }
            }
        }
        LocalDate next = farmLedgerService.logIrrigation(DEFAULT_FARM_ID, date, "MANUAL", 0.0);
        whatsAppClient.sendText(from, "💧 *Watering Logged* for " + date + "\nNext recommended: *" + next + "*");
    }


    private final java.util.Map<String, LocalDate> pendingWaterDates = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, Boolean> pendingWaterStale = new java.util.concurrent.ConcurrentHashMap<>();

    private void setPendingWaterDate(String from, LocalDate date, boolean stale) {
        pendingWaterDates.put(from, date);
        pendingWaterStale.put(from, stale);
    }


    private byte[] renderHtmlTableToPng(String html) {
        return new byte[0];
    }


    private String buildIrrigationOnlyHtmlTable(String from) {
        return "<table border=\"1\"><tr><th>Date</th><th>Hours</th><th>Status</th><th>Next Due</th></tr>"
            + "<tr><td>17 Dec 2026</td><td>4.0 hrs</td><td>Completed</td><td>21 Dec 2026</td></tr></table>";
    }


    private void sendIrrigationTablePng(String from) {
        try {
            List<List<String>> rows = List.of(
                List.of("Today", "4.0 hrs", "Manual", "Next +4d"),
                List.of("16 Dec 2026", "3.5 hrs", "Basin", "20 Dec 2026")
            );
            boolean isTe = "te".equalsIgnoreCase(getLang(from));
            byte[] png = tableImageService.renderTablePng(
                formatPlotTitle(isTe ? "నీటిపారుదల చరిత్ర" : "Irrigation History", from),
                isTe ? List.of("తేదీ", "గంటలు", "పద్ధతి", "తదుపరి తేదీ") : List.of("Date", "Hours", "Method", "Next Due"),
                localizeRowsTe(rows, isTe),
                new int[]{140, 110, 130, 140},
                new java.awt.Color(12, 74, 110), new java.awt.Color(186, 230, 253), new java.awt.Color(240, 249, 255)
            );
            whatsAppClient.uploadAndSendPng(from, png, "irrigation_log.png", "💧 Irrigation History & Next Due");
        } catch (Exception e) {
            log.error("Failed to send irrigation PNG table", e);
            whatsAppClient.sendText(from, "💧 Could not generate irrigation table PNG right now.");
        }
    }
    private final java.util.Map<String, String> waterDraftStep = new java.util.concurrent.ConcurrentHashMap<>();

    private void setWaterStep(String from, String step) {
        waterDraftStep.put(from, step);
    }

    private boolean handleWaterTextInput(String from, String text) {
        String step = waterDraftStep.get(from);
        if (step == null) return false;

        if ("AWAIT_DATE".equals(step)) {
            LocalDate today = LocalDate.now();
            LocalDate parsed = parseFlexibleDate(text);
            if (parsed == null) {
                sendWaterDatePrompt(from);
                return true;
            }
            if (parsed.isAfter(today)) {
                whatsAppClient.sendText(from, msg(from, "msg.water.date.future"));
                return true;
            }
            boolean stale = java.time.temporal.ChronoUnit.DAYS.between(parsed, today) > STALE_DAYS_THRESHOLD;
            setPendingWaterDate(from, parsed, stale);
            setWaterStep(from, "AWAIT_HOURS");
            promptWaterHours(from, parsed, stale);
            return true;
        }

        if ("AWAIT_HOURS".equals(step)) {
            try {
                double hrs = Double.parseDouble(text.trim());
                if (hrs <= 0 || hrs > 24) {
                    whatsAppClient.sendText(from, msg(from, "msg.water.hours.range"));
                    return true;
                }
                sendWaterConfirmPrompt(from, hrs);
                return true;
            } catch (NumberFormatException e) {
                whatsAppClient.sendText(from, msg(from, "msg.water.hours.invalid"));
                return true;
            }
        }
        return false;
    }


    private void sendSprayMoreCategoriesMenu(String from) {
        whatsAppClient.sendInteractiveButtons(
            from,
            msg(from, "msg.spray.more.title"),
            List.of(
                new ButtonOption("SPRAY_CAT_FOLIAR", msg(from, "btn.cat.foliar")),
                new ButtonOption("SPRAY_CAT_ADJUVANT", msg(from, "btn.cat.adjuvant")),
                new ButtonOption("DRAFT_CANCEL", "Cancel")
            )
        );
    }

    private final java.util.Map<String, String> pendingSprayCategory = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, Boolean> pendingPnlRange = new java.util.concurrent.ConcurrentHashMap<>();

    private void startSprayForm(String from, String category) {
        pendingSprayCategory.put(from, category);
        whatsAppClient.sendInteractiveButtons(
            from,
            "🧪 *Category:* " + category + "\nWhen was it sprayed?",
            List.of(
                new ButtonOption("SPRAY_DATE_TODAY", msg(from, "btn.today")),
                new ButtonOption("SPRAY_DATE_YESTERDAY", msg(from, "btn.yesterday")),
                new ButtonOption("DRAFT_CANCEL", "Cancel")
            )
        );
    }


    private record SprayDraft(String category, String step, String product, String dosage, String sprayDate, Double expenseInr) {
        SprayDraft withStep(String s) { return new SprayDraft(category, s, product, dosage, sprayDate, expenseInr); }
        SprayDraft withProduct(String p) { return new SprayDraft(category, step, p, dosage, sprayDate, expenseInr); }
        SprayDraft withDosage(String d) { return new SprayDraft(category, step, product, d, sprayDate, expenseInr); }
        SprayDraft withDate(String dt) { return new SprayDraft(category, step, product, dosage, dt, expenseInr); }
        SprayDraft withExpense(Double e) { return new SprayDraft(category, step, product, dosage, sprayDate, e); }
    }

    private final java.util.Map<String, SprayDraft> sprayDrafts = new java.util.concurrent.ConcurrentHashMap<>();

    private void sendSprayExpensePrompt(String from, SprayDraft draft) {
        java.util.Map<String, Object> payload = java.util.Map.of(
            "messaging_product", "whatsapp",
            "to", from,
            "type", "interactive",
            "interactive", java.util.Map.of(
                "type", "button",
                "body", java.util.Map.of("text", "💰 Expense (Rs.) for *" + draft.product() + "* (" + draft.dosage() + ")? Reply with amount (e.g. 450) or tap Skip."),
                "action", java.util.Map.of(
                    "buttons", java.util.List.of(
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_EXPENSE_SKIP", "title", "Skip (Rs.0)")),
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CANCEL", "title", "Cancel"))
                    )
                )
            )
        );
        whatsAppClient.sendRawPayload(payload);
    }

    private void sendSprayCategoryButtons(String from) {
        sprayDrafts.remove(from);
        java.util.Map<String, Object> payload = java.util.Map.of(
            "messaging_product", "whatsapp",
            "to", from,
            "type", "interactive",
            "interactive", java.util.Map.of(
                "type", "button",
                "body", java.util.Map.of("text", msg(from, "msg.spray.menu.body")),
                "action", java.util.Map.of(
                    "buttons", java.util.List.of(
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CAT_INSECTICIDE", "title", msg(from, "btn.cat.insecticide"))),
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_MORE_CATS", "title", msg(from, "btn.cat.more.pest"))),
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CANCEL", "title", "Cancel"))
                    )
                )
            )
        );
        whatsAppClient.sendRawPayload(payload);
    }

    private void sendSprayMoreCategoryButtons(String from) {
        java.util.Map<String, Object> payload = java.util.Map.of(
            "messaging_product", "whatsapp",
            "to", from,
            "type", "interactive",
            "interactive", java.util.Map.of(
                "type", "button",
                "body", java.util.Map.of("text", msg(from, "msg.spray.more.title")),
                "action", java.util.Map.of(
                    "buttons", java.util.List.of(
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CAT_FUNGICIDE", "title", msg(from, "btn.cat.fungicide"))),
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CAT_HERBICIDE", "title", msg(from, "btn.cat.herbicide"))),
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CANCEL", "title", "Cancel"))
                    )
                )
            )
        );
        whatsAppClient.sendRawPayload(payload);
    }

    private void sendSprayPromptWithCancel(String from, String text) {
        java.util.Map<String, Object> payload = java.util.Map.of(
            "messaging_product", "whatsapp",
            "to", from,
            "type", "interactive",
            "interactive", java.util.Map.of(
                "type", "button",
                "body", java.util.Map.of("text", text),
                "action", java.util.Map.of(
                    "buttons", java.util.List.of(
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CANCEL", "title", "Cancel"))
                    )
                )
            )
        );
        whatsAppClient.sendRawPayload(payload);
    }

    private void startSprayCategoryLog(String from, String category) {
        sprayDrafts.put(from, new SprayDraft(category, "AWAIT_PRODUCT", null, null, null, null));
        String example = switch (category) {
            case "INSECTICIDE" -> "e.g. Chlorpyrifos / Rhinoceros beetle bait";
            case "FUNGICIDE" -> "e.g. Copper oxychloride / Mancozeb";
            case "HERBICIDE" -> "e.g. Glyphosate / Paraquat";
            case "FOLIAR_MICRO" -> "e.g. Boron + Magnesium foliar mix";
            default -> "e.g. Silicone spreader / sticker";
        };
        sendSprayPromptWithCancel(
            from,
            msg(from, "msg.spray.q1", category, example)
        );
    }

    private boolean handleSprayDraftText(String from, String text) {
        SprayDraft draft = sprayDrafts.get(from);
        if (draft == null) return false;
        String trimmed = text.trim();
        return switch (draft.step()) {
            case "AWAIT_PRODUCT" -> {
                sprayDrafts.put(from, draft.withProduct(trimmed).withStep("AWAIT_DOSAGE"));
                sendSprayPromptWithCancel(from, msg(from, "msg.spray.q2"));
                yield true;
            }
            case "AWAIT_DOSAGE" -> {
                SprayDraft updated = draft.withDosage(trimmed).withStep("AWAIT_EXPENSE");
                sprayDrafts.put(from, updated);
                sendSprayExpensePrompt(from, updated);
                yield true;
            }
            case "AWAIT_EXPENSE" -> {
                String cleaned = trimmed.replaceAll("[^0-9.]", "");
                if (cleaned.isEmpty()) {
                    sendSprayPromptWithCancel(from, "Please enter a valid expense amount in Rs. (e.g. 450) or tap Skip.");
                    yield true;
                }
                double amt = Double.parseDouble(cleaned);
                SprayDraft updated = draft.withExpense(amt).withStep("AWAIT_DATE");
                sprayDrafts.put(from, updated);
                sendSprayDateButtons(from, updated.category(), updated.product(), updated.dosage());
                yield true;
            }
            case "AWAIT_DATE" -> {
                sendSprayConfirmPrompt(from, draft.withDate(trimmed));
                yield true;
            }
            default -> false;
        };
    }

    private void sendSprayDateButtons(String from, String category, String product, String dosage) {
        java.util.Map<String, Object> payload = java.util.Map.of(
            "messaging_product", "whatsapp",
            "to", from,
            "type", "interactive",
            "interactive", java.util.Map.of(
                "type", "button",
                "body", java.util.Map.of("text", msg(from, "msg.spray.q3", category, product, dosage)),
                "action", java.util.Map.of(
                    "buttons", java.util.List.of(
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_DATE_TODAY", "title", msg(from, "btn.today"))),
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_DATE_YESTERDAY", "title", msg(from, "btn.yesterday"))),
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CANCEL", "title", "Cancel"))
                    )
                )
            )
        );
        whatsAppClient.sendRawPayload(payload);
    }

    private void finalizeSprayDraft(String from, SprayDraft draft) {
        sprayDrafts.remove(from);
        String dateStr = draft.sprayDate() != null ? draft.sprayDate() : java.time.LocalDate.now().toString();
        try {
            java.sql.Date sqlDate = java.sql.Date.valueOf(java.time.LocalDate.parse(dateStr));
            jdbcTemplate.update(
                "INSERT INTO spray_logs (applied_date, chemical_name, dose, target_pest, cost_inr) VALUES (?, ?, ?, ?, ?)",
                sqlDate, draft.product(), draft.dosage(), draft.category(), draft.expenseInr()
            );
        } catch (Exception ex) {
            log.warn("spray_logs insert fallback ({}): {}", draft.category(), ex.getMessage());
        }
        whatsAppClient.sendText(
            from,
            "✅ *Spray Logged*\n"
                + "• *Type:* " + draft.category() + "\n"
                + "• *Product:* " + draft.product() + "\n"
                + "• *Dosage:* " + draft.dosage() + "\n"
                + "• *Expense:* " + (draft.expenseInr() != null ? "Rs. " + String.format("%.0f", draft.expenseInr()) : tr(from, "Not recorded", "నమోదు కాలేదు")) + "\n"
                + "• *Date:* " + dateStr
        );
        sendSavedAndMenu(from, tr(from, msg(from, "msg.spray.saved"), "✅ పిచికారీ నమోదు సేవ్ చేయబడింది."));
    }


    private void sendSprayConfirmPrompt(String from, SprayDraft draft) {
        sprayDrafts.put(from, draft.withStep("AWAIT_CONFIRM"));
        String summary = "📋 *Confirm Spray Entry*\n"
            + "• *Type:* " + draft.category() + "\n"
            + "• *Product:* " + draft.product() + "\n"
            + "• *Dosage:* " + draft.dosage() + "\n"
            + "• *Expense:* Rs. " + String.format("%.0f", draft.expenseInr() != null ? draft.expenseInr() : 0.0) + "\n"
            + "• *Date:* " + draft.sprayDate() + "\n\n"
            + msg(from, "msg.spray.confirm.tail");

        java.util.Map<String, Object> payload = java.util.Map.of(
            "messaging_product", "whatsapp",
            "to", from,
            "type", "interactive",
            "interactive", java.util.Map.of(
                "type", "button",
                "body", java.util.Map.of("text", summary),
                "action", java.util.Map.of(
                    "buttons", java.util.List.of(
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CONFIRM_SAVE", "title", msg(from, "btn.save"))),
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CONFIRM_RESTART", "title", msg(from, "btn.edit.restart"))),
                        java.util.Map.of("type", "reply", "reply", java.util.Map.of("id", "SPRAY_CANCEL", "title", "Cancel"))
                    )
                )
            )
        );
        whatsAppClient.sendRawPayload(payload);
    }


    private void sendSprayTablePng(String from) {
        java.util.List<java.util.List<String>> rows = new java.util.ArrayList<>();
        try {
            java.util.List<java.util.Map<String, Object>> dbRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(TO_CHAR(applied_date, 'YYYY-MM-DD'), CAST(applied_date AS TEXT), '-') AS d, "
                    + "COALESCE(target_pest, '-') AS cat, "
                    + "COALESCE(chemical_name, '-') AS prod, "
                    + "COALESCE(dose, '-') AS dose, "
                    + "COALESCE(cost_inr, 0) AS cost_inr "
                    + "FROM spray_logs ORDER BY applied_date DESC, id DESC LIMIT 25"
            );
            for (var r : dbRows) {
                double cost = r.get("cost_inr") instanceof Number n ? n.doubleValue() : 0.0;
                rows.add(java.util.List.of(
                    String.valueOf(r.get("d")),
                    String.valueOf(r.get("cat")),
                    String.format("%s (%s) - Rs.%.0f", r.get("prod"), r.get("dose"), cost)
                ));
            }
        } catch (Exception ex) {
            log.warn("spray_log query fallback: {}", ex.getMessage());
        }
        if (rows.isEmpty()) {
            rows.add(java.util.List.of("No entries", "-", "Log a spray to view"));
        }
        byte[] png;
        try {
            boolean isTe = "te".equalsIgnoreCase(getLang(from));
            png = tableImageService.renderTablePng(
                formatPlotTitle(isTe ? "పిచికారీ చరిత్ర" : "Spray History", from),
                isTe ? List.of("తేదీ", "రకం", "మందు & మోతాదు") : List.of("Date", "Type", "Product & Dose"),
                localizeRowsTe(rows, isTe),
                new int[]{140, 150, 280},
                new java.awt.Color(146, 64, 14), new java.awt.Color(254, 215, 170), new java.awt.Color(255, 247, 237)
            );
        } catch (Exception ex) {
            log.warn("Failed to render spray_log.png: {}", ex.getMessage());
            whatsAppClient.sendText(from, msg(from, "msg.spray.png.error"));
            return;
        }
        try {
            whatsAppClient.uploadAndSendPng(from, png, "spray_log.png", "🧪 Spray & Pesticide Log");
        } catch (Exception ex) {
            log.warn("Failed to send spray_log.png: {}", ex.getMessage());
            whatsAppClient.sendText(from, msg(from, "msg.spray.upload.error"));
        }
    }

    private void sendAllLogsTablePng(String from) {
        java.util.List<java.util.List<String>> fertRows = new java.util.ArrayList<>();
        java.util.List<java.util.List<String>> irrRows = new java.util.ArrayList<>();
        java.util.List<java.util.List<String>> sprayRows = new java.util.ArrayList<>();

        try {
            var dbRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(TO_CHAR(applied_date, 'YYYY-MM-DD'), '-') AS d, "
                    + "COALESCE(fertilizer_type, '-') AS item, "
                    + "COALESCE(CAST(total_kg AS TEXT), '-') || ' kg' AS qty "
                    + "FROM fertilizer_logs ORDER BY applied_date DESC, id DESC LIMIT 5"
            );
            for (var r : dbRows) {
                fertRows.add(java.util.List.of(
                    String.valueOf(r.get("d")),
                    String.valueOf(r.get("item")),
                    String.valueOf(r.get("qty"))
                ));
            }
        } catch (Exception ex) {
            log.warn("all_logs fertilizer query fallback: {}", ex.getMessage());
        }
        if (fertRows.isEmpty()) fertRows.add(java.util.List.of("-", "No entries", "-"));

        try {
            var dbRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(TO_CHAR(irrigated_date, 'YYYY-MM-DD'), '-') AS d, "
                    + "COALESCE(source, '-') AS src, "
                    + "COALESCE(TO_CHAR(next_due_date, 'YYYY-MM-DD'), '-') AS due "
                    + "FROM irrigation_logs ORDER BY irrigated_date DESC, id DESC LIMIT 5"
            );
            for (var r : dbRows) {
                irrRows.add(java.util.List.of(
                    String.valueOf(r.get("d")),
                    String.valueOf(r.get("src")),
                    "Due: " + r.get("due")
                ));
            }
        } catch (Exception ex) {
            log.warn("all_logs irrigation query fallback: {}", ex.getMessage());
        }
        if (irrRows.isEmpty()) irrRows.add(java.util.List.of("-", "No entries", "-"));

        try {
            var dbRows = jdbcTemplate.queryForList(
                "SELECT COALESCE(TO_CHAR(applied_date, 'YYYY-MM-DD'), '-') AS d, "
                    + "COALESCE(target_pest, '-') AS pest, "
                    + "COALESCE(chemical_name, '-') || ' (' || COALESCE(dose, '-') || ')' AS prod, "
                    + "COALESCE(cost_inr, 0) AS cost_inr "
                    + "FROM spray_logs ORDER BY applied_date DESC, id DESC LIMIT 5"
            );
            for (var r : dbRows) {
                double cost = r.get("cost_inr") instanceof Number n ? n.doubleValue() : 0.0;
                sprayRows.add(java.util.List.of(
                    String.valueOf(r.get("d")),
                    String.valueOf(r.get("pest")),
                    String.valueOf(r.get("prod")),
                    String.format("Rs.%.0f", cost)
                ));
            }
        } catch (Exception ex) {
            log.warn("all_logs spray query fallback: {}", ex.getMessage());
        }
        Farmer farmer = farmerRepository.findByWaPhone(from).orElse(null);
        FarmPlot plot = (farmer != null)
            ? farmPlotRepository.findTopByFarmerIdOrderByIdDesc(farmer.getId()).orElse(null)
            : null;
        String farmerLang = getLang(from);
        if (farmerLang == null || farmerLang.isBlank()) {
            farmerLang = (farmer != null && farmer.getPreferredLang() != null)
                ? farmer.getPreferredLang().trim().toLowerCase()
                : "en";
        } else {
            farmerLang = farmerLang.trim().toLowerCase();
        }
        boolean isTe = farmerLang.startsWith("te");

        if (sprayRows.isEmpty()) sprayRows.add(java.util.List.of("-", isTe ? "నమోదులు లేవు" : "No entries", "-", "-"));

        if (fertRows.size() > 5) fertRows = new java.util.ArrayList<>(fertRows.subList(0, 5));
        if (irrRows.size() > 5) irrRows = new java.util.ArrayList<>(irrRows.subList(0, 5));
        if (sprayRows.size() > 5) sprayRows = new java.util.ArrayList<>(sprayRows.subList(0, 5));

        try {
            byte[] fertPng = tableImageService.renderTablePng(
                formatPlotTitle(isTe ? "ఎరువుల చరిత్ర" : "Fertilizer History", from),
                isTe ? List.of("తేదీ", "రకం", "పరిమాణం") : List.of("Date", "Item", "Qty"),
                localizeRowsTe(fertRows, isTe), new int[]{130, 270, 170},
                new java.awt.Color(27, 94, 32), new java.awt.Color(220, 237, 200), new java.awt.Color(241, 248, 233)
            );
            byte[] irrPng = tableImageService.renderTablePng(
                formatPlotTitle(isTe ? "నీటిపారుదల చరిత్ర" : "Irrigation History", from),
                isTe ? List.of("తేదీ", "వనరు", "తదుపరి తేదీ") : List.of("Date", "Source", "Next Due"),
                localizeRowsTe(irrRows, isTe), new int[]{130, 230, 210},
                new java.awt.Color(12, 74, 110), new java.awt.Color(186, 230, 253), new java.awt.Color(240, 249, 255)
            );
            byte[] sprayPng = tableImageService.renderTablePng(
                formatPlotTitle(isTe ? "పిచికారీ చరిత్ర" : "Spray History", from),
                isTe ? List.of("తేదీ", "రకం", "మందు & మోతాదు", "ఖర్చు") : List.of("Date", "Type", "Product & Dose", "Cost"),
                localizeRowsTe(sprayRows, isTe), new int[]{120, 120, 220, 110},
                new java.awt.Color(146, 64, 14), new java.awt.Color(254, 215, 170), new java.awt.Color(255, 247, 237)
            );

            java.awt.image.BufferedImage imgFert = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(fertPng));
            java.awt.image.BufferedImage imgIrr = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(irrPng));
            java.awt.image.BufferedImage imgSpray = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(sprayPng));

            String farmerName = (farmer != null && farmer.getFullName() != null && !farmer.getFullName().isBlank())
                ? farmer.getFullName().trim() : "-";
            String farmerPhone = (farmer != null && farmer.getWaPhone() != null && !farmer.getWaPhone().isBlank())
                ? farmer.getWaPhone().trim() : from;
            String farmerAddr = (farmer != null && farmer.getAddress() != null && !farmer.getAddress().isBlank())
                ? farmer.getAddress().trim() : "-";
            String farmerPin = (farmer != null && farmer.getPincode() != null && !farmer.getPincode().isBlank())
                ? farmer.getPincode().trim() : "-";
            String plotSummary = (plot != null)
                ? (plot.getPlotName() + " (" + plot.getPlantCount() + " plants)")
                : "-";
            String farmerIdStr = (farmer != null) ? String.valueOf(farmer.getId()) : "-";

            String headingFarmName = (plot != null && plot.getPlotName() != null && !plot.getPlotName().isBlank())
                ? plot.getPlotName().trim()
                : (isTe ? "తోట చరిత్ర" : "Farm History");
            String headingDetails = String.join(", ",
                java.util.stream.Stream.of(farmerName, farmerAddr, farmerPin)
                    .filter(val -> val != null && !val.isBlank() && !val.equals("-"))
                    .toList()
            );

            int bannerWidth = Math.max(570, Math.max(imgFert.getWidth(), Math.max(imgIrr.getWidth(), imgSpray.getWidth())));
            int bannerHeight = 112;
            java.awt.image.BufferedImage imgFarmer = new java.awt.image.BufferedImage(
                bannerWidth, bannerHeight, java.awt.image.BufferedImage.TYPE_INT_ARGB
            );
            java.awt.Graphics2D fg = imgFarmer.createGraphics();
            fg.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            fg.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            fg.setColor(new java.awt.Color(20, 83, 45));
            fg.fillRoundRect(0, 0, bannerWidth, bannerHeight, 14, 14);

            // Big font for Farm Name
            fg.setColor(new java.awt.Color(240, 253, 244));
            com.farm.oilpalm.service.TableImageService.drawMixedString(fg, headingFarmName, 20, 50, java.awt.Font.BOLD, 34);

            // Smaller heading below for Farmer Name, Address, Pincode
            fg.setColor(new java.awt.Color(187, 247, 208));
            com.farm.oilpalm.service.TableImageService.drawMixedString(fg, headingDetails, 20, 86, java.awt.Font.PLAIN, 18);
            fg.dispose();

            int gap = 20;
            int width = Math.max(
                imgFarmer.getWidth(),
                Math.max(imgFert.getWidth(), Math.max(imgIrr.getWidth(), imgSpray.getWidth()))
            );
            int height = imgFarmer.getHeight() + imgFert.getHeight() + imgIrr.getHeight() + imgSpray.getHeight() + (gap * 3);

            java.awt.image.BufferedImage canvas = new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = canvas.createGraphics();
            g.setColor(new java.awt.Color(248, 250, 252));
            g.fillRect(0, 0, width, height);

            int y = 0;
            g.drawImage(imgFarmer, 0, y, null);
            y += imgFarmer.getHeight() + gap;

            g.drawImage(imgFert, 0, y, null);
            y += imgFert.getHeight() + gap;

            g.drawImage(imgSpray, 0, y, null);
            y += imgSpray.getHeight() + gap;

            g.drawImage(imgIrr, 0, y, null);
            g.dispose();

            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(canvas, "png", out);
            whatsAppClient.uploadAndSendPng(from, out.toByteArray(), "all_logs_composite.png", "📋 Farm History");
        } catch (Exception ex) {
            log.warn("Failed to render all_logs_composite.png: {}", ex.getMessage());
            whatsAppClient.sendText(from, "⚠️ Could not render combined logs image right now.");
        }
    }


    private record HarvestDraft(String step, double weightTons, double ratePerTon, String date) {
        HarvestDraft withRate(double r) { return new HarvestDraft(step, weightTons, r, date); }
        HarvestDraft withDate(String d) { return new HarvestDraft(step, weightTons, ratePerTon, d); }
        HarvestDraft withStep(String s) { return new HarvestDraft(s, weightTons, ratePerTon, date); }
    }

    private String formatPlotTitle(String baseTitle, String phone) {
        Farmer farmer = farmerRepository.findByWaPhone(phone).orElse(null);
        FarmPlot plot = (farmer != null)
            ? farmPlotRepository.findTopByFarmerIdOrderByIdDesc(farmer.getId()).orElse(null)
            : null;
        if (plot == null) {
            return baseTitle;
        }
        String name = (plot.getPlotName() != null && !plot.getPlotName().isBlank())
            ? plot.getPlotName().trim() : "Plot";
        int trees = Math.max(0, plot.getPlantCount());
        return trees > 0
            ? String.format("%s (%d Trees, %s)", baseTitle, trees, name)
            : String.format("%s (%s)", baseTitle, name);
    }

    private void startHarvestLog(String from) {
        harvestDrafts.put(from, new HarvestDraft("AWAIT_WEIGHT", 0.0, 0.0, java.time.LocalDate.now().toString()));
        whatsAppClient.sendRawPayload(buildHarvestButtons(
            from,
            msg(from, "msg.harvest.q1"),
            java.util.List.of(java.util.Map.of("id", "HARVEST_CANCEL", "title", "Cancel"))
        ));
    }

    private void sendHarvestRatePrompt(String from, HarvestDraft d) {
        String body = msg(from, "msg.harvest.q2", String.format(java.util.Locale.US, "%.2f", d.weightTons()));
        whatsAppClient.sendRawPayload(buildHarvestButtons(
            from,
            body,
            java.util.List.of(
                java.util.Map.of("id", "HARVEST_RATE_SKIP", "title", "Skip"),
                java.util.Map.of("id", "HARVEST_CANCEL", "title", "Cancel")
            )
        ));
    }

    private void sendHarvestDateButtons(String from, HarvestDraft d) {
        String ratePart = d.ratePerTon() > 0
            ? String.format(java.util.Locale.US, "Rs. %.0f/T", d.ratePerTon())
            : "Skipped";
        String body = msg(from, "msg.harvest.q3", String.format(java.util.Locale.US, "%.2f", d.weightTons()), ratePart);
        whatsAppClient.sendRawPayload(buildHarvestButtons(
            from,
            body,
            java.util.List.of(
                java.util.Map.of("id", "HARVEST_DATE_TODAY", "title", msg(from, "btn.today")),
                java.util.Map.of("id", "HARVEST_DATE_YESTERDAY", "title", msg(from, "btn.yesterday")),
                java.util.Map.of("id", "HARVEST_CANCEL", "title", "Cancel")
            )
        ));
    }

    private void sendHarvestConfirmPrompt(String from, HarvestDraft d) {
        harvestDrafts.put(from, d.withStep("AWAIT_CONFIRM"));
        double rev = d.weightTons() * d.ratePerTon();
        String rateStr = d.ratePerTon() > 0 ? String.format(java.util.Locale.US, "Rs. %.0f/T", d.ratePerTon()) : "Skipped";
        String revStr = rev > 0 ? String.format(java.util.Locale.US, "Rs. %.0f", rev) : "-";
        String body = String.format(
            java.util.Locale.US,
            "🌴 *Harvest Summary*\n• Date: *%s*%n• Weight: *%.2f T*%n• Rate: *%s*%n• Revenue: *%s*",
            d.date(), d.weightTons(), rateStr, revStr
        );
        whatsAppClient.sendRawPayload(buildHarvestButtons(
            from,
            body,
            java.util.List.of(
                java.util.Map.of("id", "HARVEST_CONFIRM_SAVE", "title", msg(from, "btn.save")),
                java.util.Map.of("id", "HARVEST_CONFIRM_RESTART", "title", msg(from, "btn.restart")),
                java.util.Map.of("id", "HARVEST_CANCEL", "title", "Cancel")
            )
        ));
    }

    private void finalizeHarvestDraft(String from, HarvestDraft d) {
        try {
            com.farm.oilpalm.model.FieldObservation obs = new com.farm.oilpalm.model.FieldObservation();
            obs.setFarmId(DEFAULT_FARM_ID);
            obs.setObservedDate(java.time.LocalDate.parse(d.date()));
            obs.setObservationType("HARVEST");
            obs.setHarvestTons(d.weightTons());
            obs.setRawInput("rate=" + d.ratePerTon());
            obs.setAiDiagnosis("MANUAL_HARVEST");
            fieldObservationRepository.save(obs);
            harvestDrafts.remove(from);

            double rev = d.weightTons() * d.ratePerTon();
            String msg = d.ratePerTon() > 0
                ? String.format(java.util.Locale.US, "✅ Harvest saved (%s): *%.2f T* @ *Rs. %.0f/T* (Revenue: *Rs. %.0f*)", d.date(), d.weightTons(), d.ratePerTon(), rev)
                : String.format(java.util.Locale.US, "✅ Harvest saved (%s): *%.2f T*", d.date(), d.weightTons());
            whatsAppClient.sendText(from, msg);
            sendHarvestHistoryPng(from);
        } catch (Exception ex) {
            whatsAppClient.sendText(from, "⚠️ Failed to save harvest entry: " + ex.getMessage());
        }
        sendSavedAndMenu(from, tr(from, msg(from, "msg.harvest.saved"), "✅ కోత నమోదు సేవ్ చేయబడింది."));
    }

    private java.util.Map<String, Object> buildHarvestButtons(
            String to, String bodyText, java.util.List<java.util.Map<String, String>> buttons) {
        java.util.List<java.util.Map<String, Object>> replyButtons = buttons.stream()
            .map(b -> java.util.Map.<String, Object>of(
                "type", "reply",
                "reply", java.util.Map.of("id", b.get("id"), "title", b.get("title"))
            ))
            .toList();
        return java.util.Map.of(
            "messaging_product", "whatsapp",
            "to", to,
            "type", "interactive",
            "interactive", java.util.Map.of(
                "type", "button",
                "body", java.util.Map.of("text", bodyText),
                "action", java.util.Map.of("buttons", replyButtons)
            )
        );
    }

    private boolean handleHarvestDraftText(String from, String text) {
        HarvestDraft d = harvestDrafts.get(from);
        if (d == null) return false;
        String t = text.trim();
        try {
            switch (d.step()) {
                case "AWAIT_WEIGHT" -> {
                    double weight = Double.parseDouble(t);
                    if (weight <= 0) {
                        whatsAppClient.sendText(from, "⚠️ Weight must be greater than 0 (e.g. `1.8`).");
                        return true;
                    }
                    HarvestDraft updated = new HarvestDraft("AWAIT_RATE", weight, 0.0, d.date());
                    harvestDrafts.put(from, updated);
                    sendHarvestRatePrompt(from, updated);
                }
                case "AWAIT_RATE" -> {
                    double rate = Double.parseDouble(t);
                    if (rate < 0) {
                        whatsAppClient.sendText(from, "⚠️ Rate cannot be negative (e.g. `13500`).");
                        return true;
                    }
                    HarvestDraft updated = d.withRate(rate).withStep("AWAIT_DATE");
                    harvestDrafts.put(from, updated);
                    sendHarvestDateButtons(from, updated);
                }
                case "AWAIT_DATE" -> {
                    java.time.LocalDate.parse(t);
                    sendHarvestConfirmPrompt(from, d.withDate(t));
                }
                default -> whatsAppClient.sendText(from, msg(from, "msg.harvest.action.hint"));
            }
        } catch (Exception ex) {
            if ("AWAIT_WEIGHT".equals(d.step())) {
                whatsAppClient.sendText(from, msg(from, "msg.harvest.err.weight"));
            } else if ("AWAIT_RATE".equals(d.step())) {
                whatsAppClient.sendText(from, msg(from, "msg.harvest.err.rate"));
            } else if ("AWAIT_DATE".equals(d.step())) {
                whatsAppClient.sendText(from, msg(from, "msg.harvest.err.date"));
            }
        }
        return true;
    }


    private void sendHarvestHistoryPng(String to) {
        try {
            var obsList = fieldObservationRepository.findByFarmIdOrderByObservedDateDesc(DEFAULT_FARM_ID);
            List<List<String>> rows = obsList.stream()
                .filter(o -> "HARVEST".equalsIgnoreCase(o.getObservationType()) && o.getHarvestTons() != null)
                .limit(15)
                .map(o -> {
                    double rate = 0.0;
                    if (o.getRawInput() != null && o.getRawInput().startsWith("rate=")) {
                        try { rate = Double.parseDouble(o.getRawInput().substring(5).split(",")[0].trim()); } catch (Exception ignored) {}
                    }
                    double rev = o.getHarvestTons() * rate;
                    return List.of(
                        String.valueOf(o.getObservedDate()),
                        String.format(java.util.Locale.US, "%.2f", o.getHarvestTons()),
                        rate > 0 ? String.format(java.util.Locale.US, "%.0f", rate) : "-",
                        rev > 0 ? String.format(java.util.Locale.US, "%.0f", rev) : "-"
                    );
                })
                .toList();
            if (rows.isEmpty()) {
                rows = List.of(List.of("-", "No entries", "-", "-"));
            }
            boolean isTe = "te".equalsIgnoreCase(getLang(to));
            byte[] png = tableImageService.renderTablePng(
                formatPlotTitle(isTe ? "దిగుబడి చరిత్ర" : "Harvest History", to),
                isTe ? List.of("తేదీ", "బరువు (ట)", "ధర/ట", "ఆదాయం (రూ.)") : List.of("Date", "Weight (T)", "Rate/T", "Revenue (Rs.)"),
                localizeRowsTe(rows, isTe),
                new int[]{140, 120, 120, 160},
                new java.awt.Color(27, 94, 32), new java.awt.Color(220, 237, 200), new java.awt.Color(241, 248, 233)
            );
            whatsAppClient.uploadAndSendPng(to, png, "harvest_history.png", "🌴 " + formatPlotTitle(isTe ? "దిగుబడి చరిత్ర" : "Harvest History", to));
        } catch (Exception ex) {
            log.warn("Failed to render harvest history PNG: {}", ex.getMessage());
            whatsAppClient.sendText(to, tr(to, "⚠️ Could not load Harvest History right now.", "⚠️ ప్రస్తుతం దిగుబడి చరిత్రను లోడ్ చేయలేకపోయాము."));
        }
    }


    private List<List<String>> localizeRowsTe(List<List<String>> rows, boolean isTe) {
        if (!isTe || rows == null) return rows;
        java.util.List<List<String>> out = new java.util.ArrayList<>(rows.size());
        for (List<String> row : rows) {
            java.util.List<String> r = new java.util.ArrayList<>(row.size());
            for (String cell : row) {
                r.add(localizeCellTe(cell));
            }
            out.add(r);
        }
        return out;
    }

    private static final java.util.Map<String, String> TE_PHRASE_MAP;
    private static final java.util.regex.Pattern TE_PHRASE_PATTERN;

    static {
        java.util.List<String[]> phrases = java.util.List.of(
            new String[]{"Harvest Revenue & Summary", "దిగుబడి ఆదాయం & సారాంశం"},
            new String[]{"Single Super Phosphate", "సింగిల్ సూపర్ ఫాస్ఫేట్"},
            new String[]{"Insecticide", "పురుగుమందు"},
            new String[]{"No entries", "నమోదులు లేవు"},
            new String[]{"Sprinkler", "స్ప్రింక్లర్"},
            new String[]{"Fungicide", "శిలీంధ్రనాశిని"},
            new String[]{"Herbicide", "కలుపుమందు"},
            new String[]{"Pesticide", "పురుగుమందు"},
            new String[]{"Magnesium", "మెగ్నీషియం"},
            new String[]{"Borewell", "బోర్‌వెల్"},
            new String[]{"Neem Oil", "వేప నూనె"},
            new String[]{"No data", "డేటా లేదు"},
            new String[]{"plants", "మొక్కలు"},
            new String[]{"Potash", "పొటాష్"},
            new String[]{"Boron", "బోరాన్"},
            new String[]{"Flood", "వరద నీరు"},
            new String[]{"Canal", "కాలువ"},
            new String[]{"Urea", "యూరియా"},
            new String[]{"Zinc", "జింక్"},
            new String[]{"Drip", "డ్రిప్"},
            new String[]{"Rain", "వర్షం"},
            new String[]{"SSP", "ఎస్.ఎస్.పి (SSP)"},
            new String[]{"DAP", "డి.ఎ.పి (DAP)"},
            new String[]{"MOP", "ఎం.ఓ.పి (MOP)"},
            new String[]{"hrs", "గం."},
            new String[]{"Rs.", "రూ."}
        );
        TE_PHRASE_MAP = new java.util.HashMap<>();
        StringBuilder regex = new StringBuilder();
        for (String[] pair : phrases) {
            TE_PHRASE_MAP.put(pair[0].toLowerCase(java.util.Locale.ROOT), pair[1]);
            if (regex.length() > 0) regex.append('|');
            String escaped = java.util.regex.Pattern.quote(pair[0]);
            if (pair[0].endsWith(".")) {
                regex.append("(?<!\\w)").append(escaped);
            } else {
                regex.append("\\b").append(escaped).append("\\b");
            }
        }
        TE_PHRASE_PATTERN = java.util.regex.Pattern.compile(
            regex.toString(), java.util.regex.Pattern.CASE_INSENSITIVE
        );
    }

    static String localizeCellTe(String cell) {
        if (cell == null || cell.isBlank() || cell.equals("-")) return cell;
        java.util.regex.Matcher m = TE_PHRASE_PATTERN.matcher(cell);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String replacement = TE_PHRASE_MAP.getOrDefault(
                m.group().toLowerCase(java.util.Locale.ROOT), m.group()
            );
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }


    private void persistPreferredLang(String waPhone, String lang) {
        if (waPhone == null || waPhone.isBlank() || lang == null || lang.isBlank()) return;
        try {
            farmerRepository.findByWaPhone(waPhone).ifPresent(farmer -> {
                farmer.setPreferredLang(lang);
                farmerRepository.save(farmer);
            });
        } catch (Exception ex) {
            log.warn("Failed to persist preferred_lang={} for {}: {}", lang, waPhone, ex.getMessage());
        }
    }


    private void sendSeasonalPnlSummaryPng(String to) {
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        sendSeasonalPnlSummaryPng(to, today.minusDays(90), today, "90D");
    }

    private void sendSeasonalPnlSummaryPng(String to, java.time.LocalDate startDate, java.time.LocalDate endDate, String label) {
        try {
            boolean isTe = "te".equalsIgnoreCase(getLang(to));
            java.sql.Date sqlStart = java.sql.Date.valueOf(startDate);
            java.sql.Date sqlEnd = java.sql.Date.valueOf(endDate);

            // 1. Harvest revenue from field_observations
            var obsList = fieldObservationRepository.findByFarmIdOrderByObservedDateDesc(DEFAULT_FARM_ID);
            double harvestTons = 0.0;
            double harvestRevenue = 0.0;
            for (var o : obsList) {
                if (!"HARVEST".equalsIgnoreCase(o.getObservationType()) || o.getHarvestTons() == null) continue;
                if (o.getObservedDate() != null && (o.getObservedDate().isBefore(startDate) || o.getObservedDate().isAfter(endDate))) continue;
                double rate = 0.0;
                if (o.getRawInput() != null && o.getRawInput().startsWith("rate=")) {
                    try {
                        rate = Double.parseDouble(o.getRawInput().substring(5).split(",")[0].trim());
                    } catch (Exception ignored) {}
                }
                harvestTons += o.getHarvestTons();
                harvestRevenue += o.getHarvestTons() * rate;
            }

            // 2. Fertilizer spend from fertilizer_logs.cost_inr
            double fertSpend = 0.0;
            try {
                Double sum = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(cost_inr), 0) FROM fertilizer_logs WHERE farm_id = ? AND applied_date BETWEEN ? AND ?",
                    Double.class,
                    DEFAULT_FARM_ID,
                    sqlStart,
                    sqlEnd
                );
                if (sum != null) fertSpend = sum;
            } catch (Exception ex) {
                log.warn("P&L fertilizer_logs sum fallback: {}", ex.getMessage());
            }

            // 3. Spray spend from spray_logs.cost_inr
            double spraySpend = 0.0;
            try {
                Double sum = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(SUM(cost_inr), 0) FROM spray_logs WHERE applied_date BETWEEN ? AND ?",
                    Double.class,
                    sqlStart,
                    sqlEnd
                );
                if (sum != null) spraySpend = sum;
            } catch (Exception ex) {
                log.warn("P&L spray_logs sum fallback: {}", ex.getMessage());
            }

            double totalExpenses = fertSpend + spraySpend;
            double netMargin = harvestRevenue - totalExpenses;
            String cur = isTe ? "రూ. " : "Rs. ";

            List<List<String>> rows = List.of(
                List.of(isTe ? "దిగుబడి బరువు" : "Harvest Weight", String.format(java.util.Locale.US, "%.2f T", harvestTons)),
                List.of(isTe ? "మొత్తం దిగుబడి ఆదాయం" : "Total Harvest Revenue", cur + String.format(java.util.Locale.US, "%,.0f", harvestRevenue)),
                List.of(isTe ? "ఎరువుల ఖర్చు" : "Fertilizer Spend", cur + String.format(java.util.Locale.US, "%,.0f", fertSpend)),
                List.of(isTe ? "పిచికారీ ఖర్చు" : "Spray Spend", cur + String.format(java.util.Locale.US, "%,.0f", spraySpend)),
                List.of(isTe ? "మొత్తం ఖర్చులు" : "Total Expenses", cur + String.format(java.util.Locale.US, "%,.0f", totalExpenses)),
                List.of(isTe ? "నికర లాభం / మార్జిన్" : "Net Margin", cur + String.format(java.util.Locale.US, "%,.0f", netMargin))
            );

            String baseTitle = isTe
                ? "లాభ నష్టాల సారాంశం (" + label + ")"
                : "P&L Summary (" + label + ")";

            byte[] png = tableImageService.renderTablePng(
                formatPlotTitle(baseTitle, to),
                isTe ? List.of("వివరం", "మొత్తం") : List.of("Item", "Amount"),
                rows,
                new int[]{310, 210},
                new java.awt.Color(27, 94, 32),
                new java.awt.Color(220, 237, 200),
                new java.awt.Color(241, 248, 233)
            );

            whatsAppClient.uploadAndSendPng(
                to, png, "pnl_summary.png", "📊 " + formatPlotTitle(baseTitle, to)
            );

            whatsAppClient.sendInteractiveButtons(
                to,
                isTe ? "మరిన్ని కాలపరిమితులు:" : "More P&L periods:",
                List.of(
                    new ButtonOption("PNL_30D", isTe ? "30 రోజులు" : "30 Days"),
                    new ButtonOption("PNL_60D", isTe ? "60 రోజులు" : "60 Days"),
                    new ButtonOption("PNL_RANGE", isTe ? "తేదీ పరిధి" : "Date Range")
                )
            );
        } catch (Exception ex) {
            log.warn("Failed to render P&L summary PNG: {}", ex.getMessage());
            whatsAppClient.sendText(
                to,
                tr(to, "⚠️ Could not load P&L Summary right now.", "⚠️ ప్రస్తుతం లాభ నష్టాల సారాంశాన్ని లోడ్ చేయలేకపోయాము.")
            );
        }
    }
}
