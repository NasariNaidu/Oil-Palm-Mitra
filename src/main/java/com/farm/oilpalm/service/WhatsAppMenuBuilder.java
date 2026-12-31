package com.farm.oilpalm.service;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class WhatsAppMenuBuilder {

    public Map<String, Object> buildMainMenuList(String to) {
        return buildMainMenuList(to, "en");
    }

    public Map<String, Object> buildMainMenuList(String to, String lang) {
        boolean te = "te".equalsIgnoreCase(lang);

        String headerText = te
            ? "Oil Palm Mitra - \u0c05\u0c02\u0c2a\u0c3e\u0c2a\u0c41\u0c30\u0c02"
            : "Oil Palm Mitra - Ampapuram";
        String bodyText = te
            ? "2.65 \u0c0e\u0c15\u0c30\u0c3e\u0c32\u0c41 (210 \u0c1a\u0c46\u0c1f\u0c4d\u0c32\u0c41) \u0c2e\u0c46\u0c28\u0c42. \u0c12\u0c15 \u0c06\u0c2a\u0c4d\u0c37\u0c28\u0c4d \u0c0e\u0c02\u0c1a\u0c41\u0c15\u0c4b\u0c02\u0c21\u0c3f."
            : "2.65 acres (210 trees) menu. Select an option below.";
        String footerText = te
            ? "\u0c2e\u0c46\u0c28\u0c42 \u0c24\u0c46\u0c30\u0c35\u0c3e\u0c32\u0c02\u0c1f\u0c47 \u0c28\u0c4b\u0c15\u0c4d\u0c15\u0c02\u0c21\u0c3f"
            : "Tap Farm Menu to open";
        String buttonText = te ? "\u0c2e\u0c46\u0c28\u0c42" : "Farm Menu";
        String mgmtTitle = te ? "\u0c28\u0c3f\u0c30\u0c4d\u0c35\u0c39\u0c23" : "Management";
        String accountsTitle = te ? "\u0c16\u0c3e\u0c24\u0c3e\u0c32\u0c41" : "Accounts";

        var managementRows = List.of(
            Map.of(
                "id", "MENU_FERTILIZER",
                "title", te ? "\u0c0e\u0c30\u0c41\u0c35\u0c41\u0c32 \u0c37\u0c46\u0c21\u0c4d\u0c2f\u0c42\u0c32\u0c4d" : "Fertilizer Schedule",
                "description", te ? "\u0c35\u0c47\u0c38\u0c3f\u0c28 \u0c24\u0c47\u0c26\u0c40 & \u0c24\u0c26\u0c41\u0c2a\u0c30\u0c3f \u0c17\u0c21\u0c41\u0c35\u0c41" : "Last applied & next due date"
            ),
            Map.of(
                "id", "MENU_IRRIGATION",
                "title", te ? "\u0c28\u0c40\u0c1f\u0c3f\u0c2a\u0c3e\u0c30\u0c41\u0c26\u0c32" : "Irrigation Tracker",
                "description", te ? "\u0c1a\u0c3f\u0c35\u0c30\u0c3f \u0c24\u0c3e\u0c21\u0c3f & \u0c37\u0c46\u0c21\u0c4d\u0c2f\u0c42\u0c32\u0c4d" : "Last watering & next schedule"
            ),
            Map.of(
                "id", "MENU_SPRAY",
                "title", te ? "\u0c2a\u0c3f\u0c1a\u0c3f\u0c15\u0c3e\u0c30\u0c40" : "Spray & Pesticide",
                "description", te ? "\u0c2e\u0c02\u0c26\u0c41\u0c32\u0c41 & \u0c24\u0c47\u0c26\u0c40\u0c32\u0c41" : "Chemicals applied & dates"
            ),
            Map.of(
                "id", "MENU_HARVEST_TRACKER",
                "title", te ? "\u0c15\u0c4b\u0c24 \u0c1f\u0c4d\u0c30\u0c3e\u0c15\u0c30\u0c4d" : "Harvest Tracker",
                "description", te ? "\u0c24\u0c3e\u0c1c\u0c3e \u0c15\u0c4b\u0c24, \u0c28\u0c2e\u0c4b\u0c26\u0c41 & \u0c1a\u0c30\u0c3f\u0c24\u0c4d\u0c30" : "Latest harvest, log & history"
            ),
            Map.of(
                "id", "TABLE_ALL",
                "title", te ? "\u0c2a\u0c4b\u0c32\u0c02 \u0c1a\u0c30\u0c3f\u0c24\u0c4d\u0c30" : "Farm History",
                "description", te ? "\u0c0e\u0c30\u0c41\u0c35\u0c41, \u0c28\u0c40\u0c30\u0c41, \u0c2a\u0c3f\u0c1a\u0c3f\u0c15\u0c3e\u0c30\u0c40 \u0c1a\u0c30\u0c3f\u0c24\u0c4d\u0c30" : "Fertilizer, irrigation & spray history"
            )
        );

        var accountRows = List.of(
            Map.of(
                "id", "MENU_EXPENSE",
                "title", te ? "\u0c16\u0c30\u0c4d\u0c1a\u0c41\u0c32 \u0c16\u0c3e\u0c24\u0c3e" : "Expense Ledger",
                "description", te ? "\u0c07\u0c28\u0c4d\u0c2a\u0c41\u0c1f\u0c4d\u0c38\u0c4d\u0c15\u0c41 \u0c16\u0c30\u0c4d\u0c1a\u0c41 \u0c1a\u0c47\u0c38\u0c3f\u0c02\u0c26\u0c3f" : "Money spent on inputs"
            ),
            Map.of(
                "id", "MENU_HARVEST",
                "title", te ? "\u0c15\u0c4b\u0c24 \u0c06\u0c26\u0c3e\u0c2f\u0c02" : "Harvest Revenue",
                "description", te ? "\u0c06\u0c26\u0c3e\u0c2f\u0c02, \u0c2c\u0c30\u0c41\u0c35\u0c41, \u0c30\u0c47\u0c1f\u0c41" : "Revenue, weight, rate & summary"
            ),
            Map.of(
                "id", "LANG_MENU",
                "title", te ? "\u0c2d\u0c3e\u0c37 (EN/\u0c24\u0c46)" : "Language (EN/TE)",
                "description", te ? "English \u0c32\u0c47\u0c26\u0c3e \u0c24\u0c46\u0c32\u0c41\u0c17\u0c41 \u0c2e\u0c3e\u0c30\u0c4d\u0c1a\u0c02\u0c21\u0c3f" : "Switch English or Telugu"
            )
        );

        return Map.of(
            "messaging_product", "whatsapp",
            "to", to,
            "type", "interactive",
            "interactive", Map.of(
                "type", "list",
                "header", Map.of("type", "text", "text", headerText),
                "body", Map.of("text", bodyText),
                "footer", Map.of("text", footerText),
                "action", Map.of(
                    "button", buttonText,
                    "sections", List.of(
                        Map.of("title", mgmtTitle, "rows", managementRows),
                        Map.of("title", accountsTitle, "rows", accountRows)
                    )
                )
            )
        );
    }

    public Map<String, Object> buildStatusCardWithButtons(
            String to, String cardText, String doneId, String logId, String tableId) {
        return buildStatusCardWithButtons(to, cardText, doneId, logId, tableId, "Full History", "en");
    }

    public Map<String, Object> buildStatusCardWithButtons(
            String to, String cardText, String doneId, String logId, String tableId, String tableLabel) {
        return buildStatusCardWithButtons(to, cardText, doneId, logId, tableId, tableLabel, "en");
    }

    public Map<String, Object> buildStatusCardWithButtons(
            String to, String cardText, String doneId, String logId, String tableId, String tableLabel, String lang) {
        boolean te = "te".equalsIgnoreCase(lang);
        String doneLabel = te ? "\u0c08\u0c30\u0c4b\u0c1c\u0c41 \u0c2a\u0c42\u0c30\u0c4d\u0c24\u0c3f" : "Mark Done Today";
        String logLabel = te ? "\u0c15\u0c4a\u0c24\u0c4d\u0c24 \u0c28\u0c2e\u0c4b\u0c26\u0c41" : "Log New Entry";
        String resolvedTableLabel = (te && "Full History".equals(tableLabel))
            ? "\u0c2a\u0c42\u0c30\u0c4d\u0c24\u0c3f \u0c1a\u0c30\u0c3f\u0c24\u0c4d\u0c30"
            : tableLabel;

        return Map.of(
            "messaging_product", "whatsapp",
            "to", to,
            "type", "interactive",
            "interactive", Map.of(
                "type", "button",
                "body", Map.of("text", cardText),
                "action", Map.of(
                    "buttons", List.of(
                        Map.of("type", "reply", "reply", Map.of("id", doneId, "title", doneLabel)),
                        Map.of("type", "reply", "reply", Map.of("id", logId, "title", logLabel)),
                        Map.of("type", "reply", "reply", Map.of("id", tableId, "title", resolvedTableLabel))
                    )
                )
            )
        );
    }
}
