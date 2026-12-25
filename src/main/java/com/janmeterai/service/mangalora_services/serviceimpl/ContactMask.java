package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Redact customer-facing copies only. The provider's editable profile stays intact. */
final class ContactMask {
    private ContactMask() {}

    private static final Pattern CONTACT = Pattern.compile(
            "(?i)(?:^|[^a-z])(?:mobile|phone|whats[ _-]*app|contact|alternate|tel|telephone|landline|cell)"
            + "(?:[ _.-]*(?:number|no\\.?|phone|mobile|contact|link|url|[0-9]++)){0,4}$");
    private static final Pattern NUMERIC_FIELD = Pattern.compile(
            "(?i)(?:price|rent|charge|amount|cost|rate|fee|deposit|discount|total|latitude|longitude|capacity)");
    private static final Pattern AMOUNT = Pattern.compile("[₹+\\-]?[0-9,. ]+");
    private static final Pattern NON_DIGITS = Pattern.compile("[^\\p{Nd}]");
    private static final Pattern MASKED = Pattern.compile("\\p{Nd}{2}\\*+\\p{Nd}{2}");

    // Match contact links before generic web URLs. Preserve opaque IDs, media links,
    // map coordinates, dates and currency amounts when scanning customer-visible text.
    private static final String NUMBER = "\\+?\\p{Nd}(?:[\\h().-]{0,4}\\p{Nd}){6,14}(?!\\p{Nd})";
    private static final String WHATSAPP = "(?:https?://)?(?:[\\w-]+\\.)?(?:wa\\.me|whatsapp\\.com)/";
    private static final Pattern TOKEN = Pattern.compile(
            "(?i)(?<link>\\b(?:(?:tel|sms|callto|whatsapp):\\h*|" + WHATSAPP
            + "|https?://\\S*(?:[?&](?:phone|mobile|whatsapp)=|=" + WHATSAPP + "))(?:" + NUMBER + ")?\\S*)"
            + "|https?://\\S+|[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"
            + "|\\d{4}-\\d{2}-\\d{2}|\\d{1,2}\\.\\d+,\\h*-?\\d{1,3}\\.\\d+|(?:₹|INR|Rs\\.?)\\h*\\d[\\d,.]*"
            + "|(?<number>" + NUMBER + ")");

    static Data mask(Data data) {
        Map<String,String> fields = new LinkedHashMap<>();
        Map<String,List<String>> albums = new LinkedHashMap<>();
        // Custom service names can occur both in the lists and in their field paths.
        data.fields().forEach((key,value) -> fields.put(text(key), field(key,value)));
        data.albums().forEach((key,values) ->
                albums.put(text(key),values.stream().map(v -> field(key,v)).toList()));
        return new Data(fields,albums,data.services().stream().map(ContactMask::text).toList(),
                data.images().stream().map(ContactMask::text).toList());
    }

    private static String field(String key, String value) {
        if (value==null || value.isBlank()) return value;
        String label=key.substring(key.lastIndexOf('/')+1);
        if (CONTACT.matcher(label).find()) return number(value);
        if (AMOUNT.matcher(value).matches() && NUMERIC_FIELD.matcher(label).find()) return value;
        return text(value);
    }

    static String text(String value) {
        if (value==null || value.isEmpty()) return value;
        return TOKEN.matcher(value).replaceAll(match -> {
            if (match.group(1)!=null || match.group(2)!=null) return number(match.group());
            return java.util.regex.Matcher.quoteReplacement(match.group());
        });
    }

    private static String number(String value) {
        if (MASKED.matcher(value).matches()) return value;
        String digits=NON_DIGITS.matcher(value).replaceAll("");
        int length=digits.codePointCount(0,digits.length());
        if (length<=4 || length>15) return "****";
        return digits.substring(0,digits.offsetByCodePoints(0,2))+"*".repeat(length-4)
                +digits.substring(digits.offsetByCodePoints(0,length-2));
    }
}
