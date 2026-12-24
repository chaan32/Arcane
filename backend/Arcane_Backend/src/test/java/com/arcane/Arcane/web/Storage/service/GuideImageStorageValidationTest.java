package com.arcane.Arcane.web.Storage.service;

import com.arcane.Arcane.common.Storage.S3StorageProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.*;

class GuideImageStorageValidationTest {
    private final GuideImageStorageService storage = new GuideImageStorageService(null, new S3StorageProperties());

    @Test
    void decodesRealImagesAndRejectsWrongTypeOrDamagedContent() throws Exception {
        var image = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", image);
        byte[] png = image.toByteArray();
        assertThat(storage.validateImage(new MockMultipartFile("file", "sample.png", "image/png", png)))
                .isEqualTo("image/png");
        assertThatThrownBy(() -> storage.validateImage(new MockMultipartFile("file", "sample.jpg", "image/jpeg", png)))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> storage.validateImage(new MockMultipartFile("file", "sample.png", "image/png",
                java.util.Arrays.copyOf(png, 16)))).isInstanceOf(ResponseStatusException.class);
    }
}
