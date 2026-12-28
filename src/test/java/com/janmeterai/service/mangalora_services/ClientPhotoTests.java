package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.auth.JwtAccess;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.service.DeviceSessions;
import com.janmeterai.service.mangalora_services.serviceimpl.ClientPhotoService;
import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class ClientPhotoTests {
    private static final String PATH = "/api/client/photo";
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired DeviceSessions sessions;
    @Autowired JwtAccess jwt;
    @Autowired ClientPhotoService photos;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    private MockMvc api;
    private UserEntity customer;
    private String first,second;

    private String login(UserEntity person) throws Exception {
        return "Bearer " + jwt.issue(sessions.open(person,"Phone","LOGIN")).accessToken();
    }

    @BeforeEach void setup() throws Exception {
        api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        customer = users.saveAndFlush(new UserEntity("Client One","photoone","one@example.invalid",
                "0000008921","unused",UserRole.APP_USER));
        first = login(customer);
        second = login(users.saveAndFlush(new UserEntity("Client Two","phototwo","two@example.invalid",
                "0000008922","unused",UserRole.APP_USER)));
    }

    private byte[] jpeg(int width, int height) throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB),"jpeg",out);
        return out.toByteArray();
    }

    private UUID challenge() throws Exception {
        var response = api.perform(post(PATH+"/challenge").header("Authorization",first))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.blinkFirst").isBoolean()).andReturn().getResponse();
        var body = json.readTree(response.getContentAsByteArray());
        assertTrue(List.of("LEFT","RIGHT").contains(body.get("turn").asString()));
        return UUID.fromString(body.get("id").asString());
    }

    private void submit(String auth, UUID challenge, byte[] bytes, int expected) throws Exception {
        api.perform(put(PATH+"/"+challenge).header("Authorization",auth)
                .contentType(MediaType.IMAGE_JPEG).content(bytes)).andExpect(status().is(expected));
    }

    private void empty(String auth) throws Exception {
        api.perform(get(PATH).header("Authorization",auth)).andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control","no-store"));
    }

    private byte[] read(String auth) throws Exception {
        return api.perform(get(PATH).header("Authorization",auth)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(content().contentType(MediaType.IMAGE_JPEG)).andReturn().getResponse().getContentAsByteArray();
    }

    @Test void onePrivatePhotoPerClientSharedAcrossTheirSessionsOnly() throws Exception {
        empty(first);
        var withComment = new ByteArrayOutputStream();
        var image = jpeg(512,512);
        withComment.write(image,0,2);
        // Insert a JPEG comment marker to verify the original metadata isn't stored.
        withComment.write(new byte[]{(byte)0xff,(byte)0xfe,0,8});
        withComment.write("SECRET".getBytes(StandardCharsets.US_ASCII));
        withComment.write(image,2,image.length-2);
        submit(first,challenge(),withComment.toByteArray(),204);
        var saved = read(first);
        assertFalse(new String(saved,StandardCharsets.ISO_8859_1).contains("SECRET"));
        assertEquals(512,ImageIO.read(new ByteArrayInputStream(saved)).getWidth());
        String anotherSession = login(customer);
        assertArrayEquals(saved,read(anotherSession));
        empty(second);
        submit(first,challenge(),jpeg(256,256),204);
        assertEquals(256,ImageIO.read(new ByteArrayInputStream(read(anotherSession))).getWidth());
        assertEquals(1,db.queryForObject("SELECT count(*) FROM client_photos WHERE user_id=?",Integer.class,customer.getId()));
    }

    @Test void challengeMustBelongToThisSessionAndBeFreshAndUnused() throws Exception {
        UUID old = challenge(), current = challenge();
        byte[] image = jpeg(160,160);
        submit(first,old,image,409);
        submit(second,current,image,409);
        submit(login(customer),current,image,409);
        empty(first);
        submit(first,current,image,204);
        submit(first,current,image,409);
        UUID expired = challenge();
        db.update("UPDATE device_sessions SET photo_challenge_expires_at=? WHERE photo_challenge=?",
                Timestamp.from(Instant.EPOCH),expired);
        submit(first,expired,jpeg(256,256),409);
        assertEquals(160,ImageIO.read(new ByteArrayInputStream(read(first))).getWidth());
    }

    @Test void rejectUnsupportedContentDimensionsAndOversizedStreams() throws Exception {
        UUID id = challenge();
        api.perform(put(PATH+"/"+id).header("Authorization",first).contentType(MediaType.IMAGE_PNG)
                .content("png")).andExpect(status().isUnsupportedMediaType());
        submit(first,id,new byte[]{(byte)0xff,(byte)0xd8,1,2,(byte)0xff,(byte)0xd9},400);
        submit(first,id,jpeg(159,159),400);
        submit(first,id,jpeg(200,210),400);
        submit(first,id,jpeg(1025,1025),400);
        byte[] tooLarge = new byte[512*1024+1];
        submit(first,id,tooLarge,413);
        var failure = assertThrows(ResponseStatusException.class,() -> photos.replace(customer.getId(),
                UUID.randomUUID(),id,-1,new ByteArrayInputStream(tooLarge)));
        assertEquals(413,failure.getStatusCode().value());
        empty(first);
    }

    @Test void privatePhotoOperationsRequireTheClientRole() throws Exception {
        String upload = PATH+"/"+UUID.randomUUID();
        api.perform(get(PATH)).andExpect(status().isUnauthorized());
        api.perform(post(PATH+"/challenge")).andExpect(status().isUnauthorized());
        api.perform(put(upload)).andExpect(status().isUnauthorized());
        for (String role : List.of("SUPER_ADMIN","ADMIN","EVENT_MANAGER","SERVICE_PROVIDER")) {
            var staff = user("staff").roles(role);
            api.perform(get(PATH).with(staff)).andExpect(status().isForbidden());
            api.perform(post(PATH+"/challenge").with(staff)).andExpect(status().isForbidden());
            api.perform(put(upload).with(staff)).andExpect(status().isForbidden());
        }
    }
}
