package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CartCatalogTests {
    private final Map<String,String> fields=new HashMap<>();
    private final Map<String,List<String>> albums=new HashMap<>();
    private final List<String> services=new ArrayList<>();

    private void list(String group, String... items) {
        albums.put(group,List.of(items));
        for (String id:items) fields.put(id+"/Name",id);
    }

    private boolean selectable(String service,String group,String id,String variant) {
        Data source=new Data(fields,albums,services,List.of());
        return CartCatalog.accepts(service,PublicProfileData.publish(service,source),group,id,variant);
    }

    private boolean selectable(String service,String group,String id) {
        return selectable(service,group,id,"");
    }

    @Test void staffChargesAndBundledExtrasAreNeverStandaloneCartItems() {
        list("Spaces","item");
        fields.put("item/Price","500");
        assertTrue(selectable("HALL","Spaces","item"));
        fields.put("item/Included","true");
        assertFalse(selectable("HALL","Spaces","item"));
        fields.remove("item/Included");
        for (var example:Map.of("HALL","Dining areas","PHOTOGRAPHER","Additional charges","MAKEUP_ARTIST","Artists",
                "CAKES","Add-ons","DECORATORS","Themes","FIRECRACKER_SERVICES","Categories").entrySet()) {
            list(example.getValue(),"item");
            assertFalse(selectable(example.getKey(),example.getValue(),"item"));
        }
        list("Shoot services","item");
        assertTrue(selectable("PHOTOGRAPHER","Shoot services","item"));
        fields.put("Active","false");
        assertFalse(selectable("PHOTOGRAPHER","Shoot services","item"));
    }

    @Test void variantIdentityIsScopedToItsParentAndGroup() {
        for (var example:Map.of("FURNITURE","Catalogue","FLORISTS","Floral products","MEHENDI","Designs",
                "CAKES","Cake designs","TRANSPORTATION","Vehicles").entrySet()) {
            String kind=example.getKey(), group=example.getValue();
            list(kind.equals("TRANSPORTATION")?"Vehicle models":group,"one","two");
            String children=switch(kind) {
                case "CAKES" -> "/Weights";
                case "TRANSPORTATION" -> "/Vehicles";
                default -> "/Variants";
            };
            list("one"+children,"red");
            list("two"+children,"blue");
            assertTrue(selectable(kind,group,"one","red"),kind);
            assertFalse(selectable(kind,group,"one","blue"),kind);
            assertFalse(selectable(kind,group,"red"),kind);
            assertFalse(selectable(kind,"one"+children,"red"),kind);
            assertEquals(children.equals("/Variants"),selectable(kind,group,"one"),kind);
            fields.put("one/Hidden","true");
            assertFalse(selectable(kind,group,"one","red"));
            fields.clear();
            albums.clear();
        }
    }

    @Test void serviceNamesAndCustomDessertIdsMustResolveToPublishedEntries() {
        services.add("Wedding");
        assertTrue(selectable("EVENT_ANCHORS","Event rates","Wedding"));
        assertFalse(selectable("EVENT_ANCHORS","Printing services","Wedding"));
        assertTrue(selectable("PRINTING_SERVICES","Printing services","Wedding"));
        assertFalse(selectable("PRINTING_SERVICES","Printing services","Unknown"));
        services.add("Kulfi");
        fields.put("item/Kulfi","custom-id");
        list("variants/custom-id","mango");
        assertTrue(selectable("DESSERTS","Desserts","Kulfi","custom-id"));
        assertTrue(selectable("DESSERTS","Desserts","Kulfi","mango"));
        assertFalse(selectable("DESSERTS","Desserts","Wedding","mango"));
        fields.put("custom-id/Hidden","true");
        assertFalse(selectable("DESSERTS","Desserts","Kulfi","mango"));
        assertFalse(selectable("DESSERTS","Desserts","Kulfi","dish/Kulfi"));
    }

    @Test void stockChangesInvalidatePackagesWithoutRemovingOtherServices() {
        for (var example:Map.of("DJ","Sound equipment","TENT","Rental items","BRIDAL_SERVICES","Products",
                "FURNITURE","Catalogue","FLORISTS","Loose flowers").entrySet()) {
            String service=example.getKey(),group=example.getValue();
            String packages=service.equals("FURNITURE")?"Wedding packages":"Packages";
            list(packages,"pack");
            list(group,"item");
            list("pack/Items","item");
            fields.put("item/Mode","Sale");
            fields.put("item/Stock","2");
            fields.put("pack/item/Qty","2");
            assertTrue(selectable(service,packages,"pack"),service);
            fields.put("item/Stock","1");
            assertFalse(selectable(service,packages,"pack"),service);
            assertTrue(selectable(service,group,"item"),service);
            fields.put("item/Stock","0");
            assertFalse(selectable(service,group,"item"),service);
            fields.clear();
            albums.clear();
        }
    }

    @Test void roomAndVehiclePackagesRequireEnoughAvailableUnits() {
        list("Rooms","suite");
        list("Packages","stay");
        list("stay/Rooms","suite");
        fields.put("suite/Count","2");
        fields.put("suite/Guests","3");
        fields.put("stay/Count","2");
        fields.put("stay/Guests","6");
        assertTrue(selectable("ACCOMMODATION","Packages","stay"));
        fields.put("stay/Guests","7");
        assertFalse(selectable("ACCOMMODATION","Packages","stay"));

        list("Vehicle models","van");
        list("van/Vehicles","left","right");
        list("Packages","transfer");
        list("transfer/Vehicle models","van");
        fields.put("transfer/Price","6000");
        fields.put("transfer/van/Km","300");
        fields.put("transfer/van/Qty","2");
        assertTrue(selectable("TRANSPORTATION","Packages","transfer"));
        fields.put("left/Hidden","true");
        assertFalse(selectable("TRANSPORTATION","Packages","transfer"));
        assertTrue(selectable("TRANSPORTATION","Vehicles","van","right"));
    }

    @Test void mandatoryComponentsAndStockApplyAcrossFunctions() {
        list("Inventory","sign");
        list("Designs","entry");
        list("entry/Items","sign");
        fields.put("entry/sign/Qty","1");
        fields.put("sign/Mode","Rental");
        fields.put("sign/Stock","1");
        list("Event packages","event");
        list("event/Functions","day","night");
        for (String part:List.of("day","night")) {
            list(part+"/Items","entry");
            fields.put(part+"/entry/Qty","1");
        }
        assertTrue(selectable("DECORATORS","Event packages","event"));
        fields.put("sign/Mode","Sale");
        assertFalse(selectable("DECORATORS","Event packages","event"));
        list("Food menu","rice");
        list("Plate packages","menu");
        list("menu/Items","rice");
        assertFalse(selectable("CATERERS","Food menu","rice"));
        assertTrue(selectable("CATERERS","Plate packages","menu"));
        fields.put("rice/Hidden","true");
        assertFalse(selectable("CATERERS","Plate packages","menu"));
    }

    @Test void productApprovalAndDateWindowsAreRechecked() {
        list("Categories","display");
        list("Products","item");
        fields.put("item/Active","true");
        fields.put("item/Visible","true");
        fields.put("item/Category","display");
        fields.put("display/Active","true");
        assertFalse(selectable("FIRECRACKER_SERVICES","Products","item"));
        fields.put("item/Approved","true");
        assertTrue(selectable("FIRECRACKER_SERVICES","Products","item"));
        fields.put("display/Active","false");
        assertFalse(selectable("FIRECRACKER_SERVICES","Products","item"));
        list("Loose flowers","roses");
        fields.put("roses/Until","2000-01-01");
        assertFalse(selectable("FLORISTS","Loose flowers","roses"));
    }
}
