package com.janmeterai.service.mangalora_services.utils;

import com.janmeterai.service.mangalora_services.model.Details;
import java.util.Locale;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

public final class AccountValidation {
    private AccountValidation() {}

    public static String clean(String value) { return value == null ? "" : value.strip(); }
    public static String loginName(String value) { return clean(value).toLowerCase(Locale.ROOT); }
    public static void check(boolean ok) { if (!ok) throw new ResponseStatusException(BAD_REQUEST); }
    private static void loginFields(String username, String email) {
        check(loginName(username).matches("[a-z0-9._-]{2,64}") && clean(email).length() <= 254
                && clean(email).matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"));
    }
    public static void contact(Details d) {
        loginFields(d.username(), d.email());
        check(!clean(d.fullName()).isBlank() && clean(d.fullName()).length() <= 160
                && clean(d.mobile()).matches("[+]?[0-9]{7,15}"));
    }
}
