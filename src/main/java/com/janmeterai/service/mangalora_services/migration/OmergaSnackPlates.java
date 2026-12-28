package com.janmeterai.service.mangalora_services.migration;

import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import liquibase.change.custom.CustomTaskChange;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import liquibase.exception.ValidationErrors;
import liquibase.resource.ResourceAccessor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Append priced plates to the original Omerga kitchens without changing existing menu IDs. */
public final class OmergaSnackPlates implements CustomTaskChange {
    // The pin migration set version 1. Sahyadri Kitchen also received the party menus in 065.
    private record Snack(String kitchen, int version, String dish, int dishPrice, String drink, int platePrice, boolean jain) {}
    private static final List<Snack> MENUS = List.of(
            new Snack("8f46cb7b-0122-52c3-847a-9f01191e93e3", 1, "Samosa", 35, "d2", 60, false),
            new Snack("aaf2d829-d71e-5076-8788-1401cbb201cd", 2, "Batata Vada", 40, "d2", 65, false),
            new Snack("8d95c8d1-266c-5f97-a8e2-acd5112f2727", 1, "Kanda Bhaji", 45, "d2", 70, false),
            new Snack("cad5af06-ad40-5ed2-a736-eeb71d0ce35f", 1, "Jain Khaman", 50, "d3", 80, true),
            new Snack("dedff4b7-c4d9-5abd-8eab-05cf754f80fc", 1, "Jain Corn Chaat", 55, "d3", 85, true),
            new Snack("a8179a27-6e48-5e65-9f31-ff936a5c3d82", 1, "Kothimbir Vadi", 50, "d2", 75, false),
            new Snack("38837c47-6b85-58e6-9e94-c7d31d8d6808", 1, "Veg Puff", 75, "d14", 90, false),
            new Snack("2e4b9b6e-2709-5e83-b716-c2b9aa296a93", 1, "Kachori", 45, "d2", 70, false),
            new Snack("8d37c937-46ce-5ff3-8196-6df7ea1e2c65", 1, "Aloo Tikki", 65, "d3", 95, false),
            new Snack("0655cae0-cfd4-5a98-9844-2c91e64d9cdf", 1, "Dabeli", 70, "d14", 85, false));

    private static void dish(ObjectNode fields, ObjectNode albums, String id, String name, int price, String preference) {
        ((ArrayNode) albums.get("Food menu")).add(id);
        fields.put(id + "/Name", name).put(id + "/Category", "Snacks")
                .put(id + "/Unit", "Per person").put(id + "/Price", Integer.toString(price))
                .put(id + "/Preference", preference).put(id + "/Spice", "Mild");
        albums.putArray(id + "/Cuisine").add("Maharashtrian");
    }

    private static void plate(ObjectNode fields, ObjectNode albums, String id, String name,
                              int price, String diet, String... dishes) {
        ((ArrayNode) albums.get("Plate packages")).add(id);
        fields.put(id + "/Name", name).put(id + "/Meal", "Snacks")
                .put(id + "/Unit", "Per plate").put(id + "/Price", Integer.toString(price))
                .put(id + "/Mode", "Fixed").put(id + "/Serving", "Limited")
                .put(id + "/Minimum guests", "50").put(id + "/Maximum guests", "1000");
        var items = albums.putArray(id + "/Items");
        for (String dish : dishes) items.add(dish);
        albums.putArray(id + "/Diet").add(diet);
        albums.putArray(id + "/Cuisine").add("Maharashtrian");
        albums.putArray(id + "/Included").add("Serving staff").add("Buffet setup");
    }

    private static String upgrade(String original, Snack snack) {
        var json = JsonMapper.shared();
        var profile = json.readTree(original);
        if (!(profile.path("fields") instanceof ObjectNode fields)
                || !(profile.path("albums") instanceof ObjectNode albums)
                || !"Omerga".equals(fields.path("City / village").asString(""))
                || !"Maharashtra".equals(fields.path("State").asString(""))
                || !fields.path("Business name").asString("").endsWith(" · Demo")
                || !(albums.path("Diet") instanceof ArrayNode diets)
                || !albums.path("Food menu").isArray() || !albums.path("Plate packages").isArray()
                || (snack.version() == 2 && !fields.has("partyDinner/Name"))
                || fields.has("snackPlate/Name") || fields.has("snackDish/Name")
                || fields.has("snackMixed/Name") || fields.has("snackChicken/Name")) return null;
        // The original menus use d2 for tea, d3 for kokum sharbat and d14 for coffee.
        String drink = fields.path(snack.drink() + "/Name").asString("");
        if (drink.isBlank()) return null;
        dish(fields, albums, "snackDish", snack.dish(), snack.dishPrice(), snack.jain() ? "Jain" : "Veg");
        plate(fields, albums, "snackPlate", snack.dish() + " & " + drink, snack.platePrice(),
                "Pure Vegetarian", "snackDish", snack.drink());
        if (snack.jain()) {
            diets.add("Jain Food");
            ((ArrayNode) albums.get("snackPlate/Diet")).add("Jain Food");
        }
        if ("Both".equals(diets.path(0).asString(""))) {
            dish(fields, albums, "snackChicken", "Chicken Tikka", 90, "Non-veg");
            plate(fields, albums, "snackMixed", "Paneer & Chicken Tikka with Kokum Sharbat",
                    snack.platePrice() + 80, "Both", "d4", "snackChicken", "d3");
        }
        return json.writeValueAsString(profile);
    }

    @Override public void execute(Database database) throws CustomChangeException {
        var connection = ((JdbcConnection) database.getConnection()).getWrappedConnection();
        try (var read = connection.prepareStatement(
                "SELECT profile_data FROM caterer_profiles WHERE id=? AND demo=TRUE AND version=? FOR UPDATE");
             var write = connection.prepareStatement(
                "UPDATE caterer_profiles SET profile_data=?, version=version+1 WHERE id=? AND demo=TRUE AND version=?");
             var unlink = connection.prepareStatement("DELETE FROM caterer_option_links WHERE caterer_id=?")) {
            for (Snack snack : MENUS) {
                UUID id = UUID.fromString(snack.kitchen());
                read.setObject(1, id);
                read.setInt(2, snack.version());
                String updated;
                try (var row = read.executeQuery()) {
                    if (!row.next()) continue;
                    updated = upgrade(row.getString(1), snack);
                }
                if (updated == null) continue;
                write.setString(1, updated);
                write.setObject(2, id);
                write.setInt(3, snack.version());
                if (write.executeUpdate() != 1) throw new CustomChangeException("Demo kitchen changed during migration");
                // CatererOptions rebuilds links for unlinked kitchens on startup, including new dishes.
                unlink.setObject(1, id);
                unlink.executeUpdate();
            }
        } catch (SQLException | RuntimeException failure) {
            throw new CustomChangeException("Could not add Omerga snack plates", failure);
        }
    }

    @Override public String getConfirmationMessage() { return "Updated Omerga demo snack plates"; }
    @Override public ValidationErrors validate(Database database) { return new ValidationErrors(); }
    @Override public void setUp() {}
    @Override public void setFileOpener(ResourceAccessor resources) {}
}
