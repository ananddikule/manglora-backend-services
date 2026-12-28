package com.janmeterai.service.mangalora_services.utils;

import com.janmeterai.service.mangalora_services.model.Details;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

public final class AccountValidation {
    private AccountValidation() {}

    public static String clean(String value) { return value == null ? "" : value.strip(); }
    public static String loginName(String value) { return clean(value).toLowerCase(Locale.ROOT); }
    public static void check(boolean ok) { if (!ok) throw new ResponseStatusException(BAD_REQUEST); }
    public static String canonicalMobile(String value) {
        String mobile = clean(value);
        if (mobile.matches("[0-9]{10}")) return "+91" + mobile;
        return mobile.startsWith("+") ? mobile : "+" + mobile;
    }
    // Older accounts can have local digits or a country code without the plus sign.
    public static List<String> mobileAliases(String canonical) {
        if(canonical.matches("[+]91[0-9]{10}"))
            return List.of(canonical, canonical.substring(1), canonical.substring(3));
        // An unprefixed ten-digit value always denotes a local Indian number.
        return canonical.length()==11 ? List.of(canonical) : List.of(canonical, canonical.substring(1));
    }
    // Legacy directory and booking records still need a unique, stable username.
    public static String newClientHandle(){
        return "client_" + UUID.randomUUID().toString().replace("-", "");
    }
    public static boolean internalClientHandle(String name){
        return name.matches("client_[a-f0-9]{32}");
    }
    public static void signupContact(Details d) {
        check(clean(d.email()).length() <= 254 && clean(d.email()).matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"));
        check(!clean(d.fullName()).isBlank() && clean(d.fullName()).length() <= 160
                && clean(d.mobile()).matches("[+]?[0-9]{7,15}"));
    }
    public static void contact(Details d) {
        check(loginName(d.username()).matches("[a-z0-9._-]{2,64}"));
        signupContact(d);
    }
}
