package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CityCatalogueTests {
    private final Map<String,String> fields = new HashMap<>();
    private final Map<String,List<String>> albums = new HashMap<>();
    private final List<String> services = new ArrayList<>();

    private List<String> rows(String kind) {
        Data raw = new Data(fields,albums,services,List.of("https://media.invalid/private.jpg"));
        Data published = PublicProfileData.publish(kind,raw);
        return CityCatalogue.rows(new PublicProfileService.Profile(UUID.randomUUID(),kind,true,published,
                true,4.5,10,false,false));
    }

    private String text(String kind) {
        return String.join("\n",rows(kind));
    }

    @Test void includesPublicUnpricedAndUnavailableItemsWithoutCopyingPrivateInformation() {
        fields.putAll(Map.of("Business name","PrivateBusiness","Contact person","PrivateContact",
                "Address","PrivateAddress","Email","private@example.com","Internal remarks","PrivateRemark",
                "itemKey/Name","Stage lights","itemKey/Stock","0","itemKey/Price","3500",
                "quote/Name","Custom sound","hidden/Name","PrivateItem"));
        fields.put("hidden/Active","false");
        fields.put("artistKey/Name","PrivateArtist");
        albums.put("DJ artists",List.of("artistKey"));
        albums.put("Lighting",List.of("itemKey","quote","hidden"));
        albums.put("Events",List.of("Birthday","https://site.invalid/path","phone 98******76","9876543210"));
        String text = text("DJ");
        assertTrue(text.contains("Stage lights") && text.contains("₹3500") && text.contains("Stock=0"));
        assertTrue(text.contains("Custom sound") && text.contains("Birthday"));
        for (String secret : List.of("Private","private","artistKey","itemKey","invalid","987654","98**"))
            assertFalse(text.contains(secret),secret);
    }

    @Test void keepsPackageContentsCapacityAndPricesEvenForLargeMultiDayEvents() {
        fields.putAll(Map.of("s/Name","Lawn","s/Seats","600","s/Price","35000","p/Name","Festival",
                "p/Price","900000","p/Days","3","p/s/Quantity","2","Caterers/Entry fee (₹)","1200"));
        albums.put("Spaces",List.of("s"));
        albums.put("Packages",List.of("p"));
        albums.put("p/Spaces",List.of("s"));
        String text = text("HALL");
        for (String value : List.of("Lawn","Seats=600","₹35000","Festival","₹900000","Days=3","×2","1200"))
            assertTrue(text.contains(value),value);
    }

    @Test void includesNamedServiceRatesAndDessertVariants() {
        services.add("Custom");
        fields.putAll(Map.of("event/Custom/Price","8765","event/Custom/Extra","950",
                "service/Custom/price","8.75","service/Custom/minimum","800","service/Custom/unit","Per card",
                "item/Custom","dishKey","dishKey/Price","46","variant/Name","Rose","variant/Price","55"));
        albums.put("variants/dishKey",List.of("variant"));
        String anchors = text("EVENT_ANCHORS");
        String printing = text("PRINTING_SERVICES");
        String desserts = text("DESSERTS");
        assertTrue(anchors.contains("₹8765") && anchors.contains("Extra=950"));
        assertTrue(printing.contains("₹8.75") && printing.contains("card") && printing.contains("800"));
        assertTrue(desserts.contains("₹46") && desserts.contains("Rose") && desserts.contains("₹55"));
        assertFalse(desserts.contains("dishKey"));
    }

    @Test void coversPerVehicleOverridesWithoutRegistrationOrContactDetails() {
        fields.putAll(Map.of("model/Name","Sedan","model/Minimum fare (₹)","1100","model/Rate","12",
                "unit/Rate","14.5","unit/Name","MH01AB1234","unit/Driver","Personal name"));
        albums.put("Vehicle models",List.of("model"));
        albums.put("model/Vehicles",List.of("unit"));
        String text = text("TRANSPORTATION");
        assertTrue(text.contains("₹/km=12") && text.contains("₹/km=14.5") && text.contains("1100"));
        assertFalse(text.contains("MH01AB1234") || text.contains("Personal name"));
    }

    @Test void boundsRowsWithoutLimitingItemsOrDiscardingTheLastRate() {
        assertFalse(rows("CAKES").isEmpty());
        albums.put("Cake designs",List.of("design"));
        fields.put("design/Name","Celebration");
        List<String> weights = new ArrayList<>();
        albums.put("design/Weights",weights);
        for (int i=1;i<=200;i++) {
            weights.add("w"+i);
            fields.put("w"+i+"/Name",i+" g");
            fields.put("w"+i+"/Price",String.valueOf(3000+i));
        }
        List<String> lines = rows("CAKES");
        assertTrue(lines.size()>1);
        assertTrue(lines.stream().allMatch(row -> row.length()<=480 && !row.isBlank()));
        String joined = String.join("\n",lines);
        for (int i=1;i<=200;i++) assertTrue(joined.contains("₹"+(3000+i)));
    }
}
