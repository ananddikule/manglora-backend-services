package com.janmeterai.service.shared;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.*;
import java.nio.ByteBuffer;

/** Only the random outbox ID travels through Kafka. Both services use the same private key. */
public final class RegistrationOtp {
    private RegistrationOtp(){}
    public enum Channel { WHATSAPP, EMAIL }
    public static final String TOPIC="manglora.registration.otp.v1";
    public static String code(String secret,UUID signup,int generation,Channel channel){
        byte[] key=Base64.getDecoder().decode(secret);
        if(key.length<32)throw new IllegalStateException("Configure MANGLORA_OTP_KEY with at least 32 random bytes");
        try{
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key,"HmacSHA256"));
            String input="signup:v1:"+signup+":"+generation+":"+channel;
            long number=Integer.toUnsignedLong(ByteBuffer.wrap(mac.doFinal(input.getBytes(StandardCharsets.UTF_8))).getInt());
            return String.format(Locale.ROOT,"%06d",1+number%999999);
        }catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
}
