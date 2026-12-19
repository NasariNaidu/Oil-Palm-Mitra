package com.farm.oilpalm.service;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class WhatsAppMenuBuilder {

    public Map<String, Object> buildMainMenuList(String to) {
        return Map.of(
            "messaging_product", "whatsapp",
            "to", to,
            "type", "interactive",
            "interactive", Map.of(
                "type", "list",
                "header", Map.of(
                    "type", "text",
                    "text", "Oil Palm Mitra - Ampapuram"
                ),
                "body", Map.of(
                    "text", "2.65 acres (210 trees) menu. Select an option below."
                ),
                "footer", Map.of(
                    "text", "Tap Farm Menu to open"
                ),
                "action", Map.of(
                    "button", "Farm Menu",
                    "sections", List.of(
                        Map.of(
                            "title", "Management",
                            "rows", List.of(
                                Map.of("id", "MENU_FERTILIZER", "title", "Fertilizer Schedule", "description", "Last applied & next due date"),
                                Map.of("id", "MENU_IRRIGATION", "title", "Irrigation Tracker", "description", "Last watering & next schedule"),
                                Map.of("id", "MENU_SPRAY", "title", "Spray & Insecticides", "description", "Chemicals applied & dates")
                            )
                        ),
                        Map.of(
                            "title", "Accounts",
                            "rows", List.of(
                                Map.of("id", "MENU_EXPENSE", "title", "Expense Ledger", "description", "Money spent on inputs"),
                                Map.of("id", "MENU_HARVEST", "title", "Harvest & Revenue", "description", "Bunch weight & payout summary")
                            )
                        )
                    )
                )
            )
        );
    }

    public Map<String, Object> buildStatusCardWithButtons(
            String to, String cardText, String doneId, String logId, String tableId) {
        return Map.of(
            "messaging_product", "whatsapp",
            "to", to,
            "type", "interactive",
            "interactive", Map.of(
                "type", "button",
                "body", Map.of("text", cardText),
                "action", Map.of(
                    "buttons", List.of(
                        Map.of("type", "reply", "reply", Map.of("id", doneId, "title", "Mark Done Today")),
                        Map.of("type", "reply", "reply", Map.of("id", logId, "title", "Log New Entry")),
                        Map.of("type", "reply", "reply", Map.of("id", tableId, "title", "View Full Table"))
                    )
                )
            )
        );
    }
}
