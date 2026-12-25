package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContactMaskTests {
    @Test void protectsBothContactFieldsWithoutMutatingTheSource() {
        Data source=new Data(Map.of("Mobile number","98765 43210","WhatsApp number","+91 (91234) 56789",
                "Contact person","Mira","Alternate phone no.","1111","p1/Mobile","  ",
                "p2/Phone number","1234567","Telephone","unknown"),Map.of(),List.of(),List.of());
        Data safe=ContactMask.mask(source);
        assertEquals("98******10",safe.fields().get("Mobile number"));
        assertEquals("91********89",safe.fields().get("WhatsApp number"));
        assertEquals("Mira",safe.fields().get("Contact person"));
        assertEquals("****",safe.fields().get("Alternate phone no."));
        assertEquals("  ",safe.fields().get("p1/Mobile"));
        assertEquals("12***67",safe.fields().get("p2/Phone number"));
        assertEquals("****",safe.fields().get("Telephone"));
        assertEquals("98765 43210",source.fields().get("Mobile number"));
        assertEquals(safe,ContactMask.mask(safe));
    }

    @Test void repeatedNumbersInCustomServicesAndAlbumsAreMaskedConsistently() {
        String label="Custom 98765-43210";
        Data safe=ContactMask.mask(new Data(Map.of("Address","Main Road, Omerga 413606, phone 98765 43210",
                "service/"+label+"/Price","500"),Map.of("Gallery",List.of("Contact 9876543210"),
                "WhatsApp",List.of("+91 98765 43210")),List.of(label),List.of()));
        assertEquals("Main Road, Omerga 413606, phone 98******10",safe.fields().get("Address"));
        assertEquals("500",safe.fields().get("service/Custom 98******10/Price"));
        assertEquals(List.of("Custom 98******10"),safe.services());
        assertEquals(List.of("Contact 98******10"),safe.albums().get("Gallery"));
        assertEquals(List.of("91********10"),safe.albums().get("WhatsApp"));
    }

    @Test void dropsContactLinkTargetsAndMasksPlainTextPhoneNumbers() {
        assertEquals("Call 98******10 or 12******90",
                ContactMask.text("Call 98765-43210 or 1234567890"));
        assertEquals("91********10",ContactMask.text("https://wa.me/919876543210"));
        assertEquals("98******10",ContactMask.text("tel:9876543210"));
        assertEquals("98******10",ContactMask.text("tel:98765 43210"));
        assertEquals("91********10",ContactMask.text("https://example.org/go?target=https://wa.me/919876543210"));
        assertEquals("91********10",ContactMask.text("https://api.whatsapp.com/send?phone=919876543210"));
        assertEquals("91********10",ContactMask.text("https://example.org/contact?mobile=919876543210"));
        assertEquals("Call 91********10",ContactMask.text("Call +91.9876543210"));
        assertEquals("WhatsApp 98******10",ContactMask.text("WhatsApp whatsapp://send?phone=9876543210"));
    }

    @Test void preservesOpaqueReferencesAndNonPhoneNumbers() {
        String id="12345678-1234-1234-1234-123456789012";
        String url="https://example.org/9876543210/image?token=a$1";
        Data source=new Data(Map.of("Latitude","17.82343662","Longitude","76.62172272","p1/Price","1038000",
                "Rental charges","1234567890","Microphone","true","Description","₹1000000 until 2027-04-01",
                "p1/Category",id),Map.of(id+"/Photos",List.of("photo:"+id,url)),List.of("Wedding"),
                List.of(url,"photo:"+id));
        assertEquals(source,ContactMask.mask(source));
    }
}
