package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.serviceimpl.ProfilePhotoService;
import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class ProfilePhotoTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ProfilePhotoService photos;

    private static final String PATH="/api/profile-photos/";
    private final UUID profile=UUID.randomUUID();
    private final RequestPostProcessor staff=user("admin").roles("ADMIN");
    private final RequestPostProcessor client=user("client").roles("APP_USER");
    private final String upload=PATH+"hall/"+profile;
    private MockMvc api;
    private byte[] jpeg;

    @BeforeEach void setup() throws Exception {
        api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        jpeg=jpeg(12,10);
    }

    private byte[] jpeg(int width,int height) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB),"jpeg",bytes);
        return bytes.toByteArray();
    }

    private String save() throws Exception {
        var response=api.perform(post(upload).with(staff).contentType(MediaType.IMAGE_JPEG).content(jpeg))
                .andExpect(status().isCreated()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).get("id").asString();
    }

    private void writeProfile(UUID id,boolean active,Map<String,List<String>> albums,List<String> images) {
        String data=json.writeValueAsString(Map.of(
                "fields",Map.of("Business name","Hall","City / village","Omerga","Active",String.valueOf(active),
                        "hidden/Visible","false"),
                "albums",albums,"images",images,"services",List.of("Wedding")));
        db.update("MERGE INTO hall_profiles(id,version,demo,profile_data) KEY(id) VALUES (?,0,false,?)",id,data);
    }

    private byte[] resized(String id,int edge,int width,int height) throws Exception {
        byte[] bytes=api.perform(get(PATH+id).param("size",String.valueOf(edge)).with(staff))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string("Cache-Control","no-store"))
                .andReturn().getResponse().getContentAsByteArray();
        var image=ImageIO.read(new ByteArrayInputStream(bytes));
        assertEquals(width,image.getWidth());
        assertEquals(height,image.getHeight());
        return bytes;
    }

    @Test void optionalSizesFitTheLongestEdgeAndLeaveOriginalsIntact() throws Exception {
        assertArrayEquals(jpeg,resized(save(),320,12,10));
        jpeg=jpeg(1200,600);
        String photo=save();
        assertTrue(resized(photo,320,320,160).length<jpeg.length);
        resized(photo,768,768,384);
        api.perform(get(PATH+photo).with(staff)).andExpect(status().isOk()).andExpect(content().bytes(jpeg));
        jpeg=jpeg(800,1600);
        resized(save(),768,384,768);
        for (String size:List.of("","0","321","-320","abc","99999999999999"))
            api.perform(get(PATH+photo).param("size",size).with(staff)).andExpect(status().isBadRequest());
    }

    @Test void cachedThumbnailsStillRequireCurrentAccess() throws Exception {
        jpeg=jpeg(1024,768);
        String photo=save(),path=PATH+photo+"?size=320";
        byte[] bytes=resized(photo,320,320,240);
        api.perform(get(path)).andExpect(status().isUnauthorized());
        api.perform(get(path).with(client)).andExpect(status().isNotFound());
        writeProfile(profile,true,Map.of("Cover image",List.of("photo:"+photo)),List.of());
        api.perform(get(path).with(client)).andExpect(status().isOk()).andExpect(content().bytes(bytes));
        UUID id=UUID.fromString(photo);
        assertSame(photos.read(id,true,null,"320"),photos.read(id,false,null,"320"));
        writeProfile(profile,true,Map.of("Private documents",List.of("photo:"+photo)),List.of());
        api.perform(get(path).with(client)).andExpect(status().isNotFound());
        writeProfile(profile,false,Map.of("Cover image",List.of("photo:"+photo)),List.of());
        api.perform(get(path).with(client)).andExpect(status().isNotFound());
    }

    @Test void customerRequiresCurrentPublicReferenceInTheOriginalProfile() throws Exception {
        String photo=save(),ref="photo:"+photo;
        assertNotEquals(photo,save());
        api.perform(get(PATH+photo).with(staff)).andExpect(status().isOk()).andExpect(content().bytes(jpeg));
        api.perform(get(PATH+photo).with(client)).andExpect(status().isNotFound());
        writeProfile(UUID.randomUUID(),true,Map.of("Cover image",List.of(ref)),List.of());
        writeProfile(profile,true,Map.of("Private documents",List.of(ref),"hidden/Photos",List.of(ref)),List.of());
        api.perform(get(PATH+photo).with(client)).andExpect(status().isNotFound());
        writeProfile(profile,true,Map.of("Cover image",List.of(ref)),List.of());
        api.perform(get(PATH+photo).with(client)).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG)).andExpect(content().bytes(jpeg))
                .andExpect(header().string("Cache-Control","no-store"));
        writeProfile(profile,true,Map.of(),List.of(ref));
        api.perform(get(PATH+photo).with(client)).andExpect(status().isOk());
        writeProfile(profile,false,Map.of(),List.of(ref));
        api.perform(get(PATH+photo).with(client)).andExpect(status().isNotFound());
        writeProfile(profile,true,Map.of(),List.of());
        api.perform(get(PATH+photo).with(client)).andExpect(status().isNotFound());
    }

    @Test void roleAndOwnershipChecks() throws Exception {
        String photo=save();
        api.perform(get(PATH+photo)).andExpect(status().isUnauthorized());
        api.perform(post(upload).contentType(MediaType.IMAGE_JPEG).content(jpeg)).andExpect(status().isUnauthorized());
        for(String role:List.of("APP_USER","EVENT_MANAGER","SERVICE_PROVIDER"))
            api.perform(post(upload).with(user("guest").roles(role)).contentType(MediaType.IMAGE_JPEG).content(jpeg))
                    .andExpect(status().isForbidden());
        api.perform(get(PATH+photo).with(user("event").roles("EVENT_MANAGER"))).andExpect(status().isForbidden());
        api.perform(get(PATH+photo).with(user("owner").roles("SUPER_ADMIN"))).andExpect(status().isOk());
        UserEntity provider=users.saveAndFlush(new UserEntity("Studio","photostudio","studio@example.invalid",
                "0000007541","disabled-for-test",UserRole.SERVICE_PROVIDER));
        var principal=authentication(UsernamePasswordAuthenticationToken.authenticated(provider,null,
                List.of(new SimpleGrantedAuthority("ROLE_SERVICE_PROVIDER"))));
        writeProfile(profile,true,Map.of("Cover image",List.of("photo:"+photo)),List.of());
        api.perform(get(PATH+photo).with(principal)).andExpect(status().isOk());
        writeProfile(profile,false,Map.of("Cover image",List.of("photo:"+photo)),List.of());
        api.perform(get(PATH+photo).with(principal)).andExpect(status().isNotFound());
        db.update("INSERT INTO provider_links(id,service,profile_id,user_id) VALUES (?,'HALL',?,?)",
                UUID.randomUUID(),profile,provider.getId());
        api.perform(get(PATH+photo).with(principal)).andExpect(status().isOk());
    }

    @Test void invalidOrOversizeUploadsAreRejectedBeforeStorage() throws Exception {
        api.perform(post(PATH+"USERS/"+profile).with(staff).contentType(MediaType.IMAGE_JPEG).content(jpeg))
                .andExpect(status().isBadRequest());
        api.perform(post(upload).with(staff).contentType(MediaType.IMAGE_PNG).content(jpeg))
                .andExpect(status().isUnsupportedMediaType());
        api.perform(post(upload).with(staff).contentType(MediaType.IMAGE_JPEG)
                .content(new byte[]{(byte)0xff,(byte)0xd8,0,0,(byte)0xff,(byte)0xd9}))
                .andExpect(status().isBadRequest());
        api.perform(post(upload).with(staff).contentType(MediaType.IMAGE_JPEG).content(jpeg(8193,1)))
                .andExpect(status().is(413));
        byte[] large=new byte[2*1024*1024+4096];
        api.perform(post(upload).with(staff).contentType(MediaType.IMAGE_JPEG).content(large))
                .andExpect(status().is(413));
        ByteArrayInputStream unknownLength=new ByteArrayInputStream(large);
        var failure=assertThrows(ResponseStatusException.class,()->photos.upload("HALL",profile,-1,unknownLength));
        assertEquals(413,failure.getStatusCode().value());
        assertEquals(4095,unknownLength.available());
        assertEquals(0L,db.queryForObject("SELECT COUNT(*) FROM profile_photos WHERE profile_id=?",Long.class,profile));
    }
}
