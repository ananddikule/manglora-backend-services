package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.Account;
import com.janmeterai.service.mangalora_services.model.Changes;
import com.janmeterai.service.mangalora_services.model.Credentials;
import com.janmeterai.service.mangalora_services.model.Details;
import com.janmeterai.service.mangalora_services.model.Device;
import com.janmeterai.service.mangalora_services.model.DeviceHistory;
import com.janmeterai.service.mangalora_services.model.Login;
import com.janmeterai.service.mangalora_services.model.LoginHistoryEntry;
import com.janmeterai.service.mangalora_services.model.Refresh;
import com.janmeterai.service.shared.UserEntity;
import com.nimbusds.jose.JOSEException;
import java.util.List;
import java.util.UUID;

public interface LoginService {
    Login login(Credentials credentials, String device) throws JOSEException;
    UUID laterLogin(UUID user, UUID current);
    Login refresh(Refresh input) throws JOSEException;
    List<DeviceHistory> historyDevices(UUID user, UUID sessionId, int page);
    List<LoginHistoryEntry> history(UUID user, UUID sessionId, int page, UUID anchor);
    void report(UserEntity user, UUID sessionId, UUID id);
    List<Device> devices(UserEntity user, UUID sessionId);
    void revoke(UserEntity user, UUID sessionId, UUID id);
    void logout(UserEntity user, UUID sessionId);
    Login change(UserEntity actor, Changes d, String device) throws JOSEException;
    List<Account> directory(Boolean clients);
    Account setActive(UUID id, boolean active);
    Account add(Details d);
    Account edit(UUID id, Details d);
}
