package com.aimeeting.platform.storage.service;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.Directory;
import com.drew.metadata.Metadata;
import com.drew.metadata.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class MediaDurationProbeService {

    private static final Logger log = LoggerFactory.getLogger(MediaDurationProbeService.class);

    private static final Pattern HH_MM_SS_PATTERN = Pattern.compile("(?:(\\d+):)?(\\d+):(\\d+)");
    private static final Pattern SECONDS_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*s");

    public Integer probeFromMultipart(MultipartFile file, String mimeType, String fileName) {
        if (file == null || file.isEmpty()) {
            return null;
        }
        try (InputStream inputStream = file.getInputStream()) {
            byte[] bytes = inputStream.readAllBytes();
            return probeFromBytes(bytes, mimeType, fileName);
        } catch (IOException ex) {
            log.warn("Failed to read multipart bytes for duration probe: {}", ex.getMessage());
            return null;
        }
    }

    public Integer probeFromBytes(byte[] bytes, String mimeType, String fileName) {
        if (bytes == null || bytes.length == 0) {
            return null;
        }

        Integer seconds = probeWithAudioSystem(bytes);
        if (seconds != null) {
            return seconds;
        }

        seconds = probeWithMetadataExtractor(bytes);
        if (seconds != null) {
            return seconds;
        }

        log.debug(
                "Unable to detect media duration, mimeType={}, fileName={}, size={}",
                mimeType,
                fileName,
                bytes.length
        );
        return null;
    }

    private Integer probeWithAudioSystem(byte[] bytes) {
        try (AudioInputStream audioInputStream = AudioSystem.getAudioInputStream(new ByteArrayInputStream(bytes))) {
            if (audioInputStream.getFormat() == null) {
                return null;
            }
            float frameRate = audioInputStream.getFormat().getFrameRate();
            long frameLength = audioInputStream.getFrameLength();
            if (frameRate <= 0 || frameLength <= 0) {
                return null;
            }
            return Math.max(0, (int) Math.round(frameLength / frameRate));
        } catch (Exception ignore) {
            return null;
        }
    }

    private Integer probeWithMetadataExtractor(byte[] bytes) {
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
            for (Directory directory : metadata.getDirectories()) {
                for (Tag tag : directory.getTags()) {
                    if (!"Duration".equalsIgnoreCase(tag.getTagName())) {
                        continue;
                    }
                    Integer seconds = parseDurationText(tag.getDescription());
                    if (seconds != null) {
                        return seconds;
                    }
                }
            }
            return null;
        } catch (ImageProcessingException | IOException ignore) {
            return null;
        }
    }

    private Integer parseDurationText(String description) {
        if (!StringUtils.hasText(description)) {
            return null;
        }
        String value = description.trim().toLowerCase(Locale.ROOT);

        Matcher hhmmss = HH_MM_SS_PATTERN.matcher(value);
        if (hhmmss.find()) {
            int hours = parseIntSafe(hhmmss.group(1));
            int minutes = parseIntSafe(hhmmss.group(2));
            int seconds = parseIntSafe(hhmmss.group(3));
            if (minutes < 60 && seconds < 60) {
                return Math.max(0, hours * 3600 + minutes * 60 + seconds);
            }
        }

        Matcher secondsMatcher = SECONDS_PATTERN.matcher(value);
        if (secondsMatcher.find()) {
            try {
                double seconds = Double.parseDouble(secondsMatcher.group(1));
                return Math.max(0, (int) Math.round(seconds));
            } catch (NumberFormatException ignore) {
                return null;
            }
        }

        return null;
    }

    private int parseIntSafe(String value) {
        if (!StringUtils.hasText(value)) {
            return 0;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignore) {
            return 0;
        }
    }
}
