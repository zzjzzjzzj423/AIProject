package com.aimeeting.platform.storage.service;

import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.storage.config.LocalStorageProperties;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.UUID;

@Service
public class LocalFileStorageService {

    private final LocalStorageProperties properties;

    public LocalFileStorageService(LocalStorageProperties properties) {
        this.properties = properties;
    }

    public String store(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("FILE_EMPTY", "Uploaded file is empty");
        }

        try {
            String extension = getExtension(file.getOriginalFilename());
            String fileName = UUID.randomUUID() + extension;
            LocalDate now = LocalDate.now();
            Path dir = Paths.get(properties.getRootDir(), String.valueOf(now.getYear()), String.valueOf(now.getMonthValue()));
            Files.createDirectories(dir);
            Path fullPath = dir.resolve(fileName).toAbsolutePath().normalize();
            file.transferTo(fullPath);
            return fullPath.toString();
        } catch (IOException ex) {
            throw new BusinessException("FILE_STORE_FAILED", "Failed to store file: " + ex.getMessage());
        }
    }

    public Resource loadAsResource(String absolutePath) {
        Path path = Paths.get(absolutePath).toAbsolutePath().normalize();
        FileSystemResource resource = new FileSystemResource(path);
        if (!resource.exists()) {
            throw new BusinessException("FILE_NOT_FOUND", "File not found: " + absolutePath);
        }
        return resource;
    }

    public byte[] readAllBytes(String absolutePath) {
        Path path = Paths.get(absolutePath).toAbsolutePath().normalize();
        try {
            return Files.readAllBytes(path);
        } catch (IOException ex) {
            throw new BusinessException("FILE_READ_FAILED", "Failed to read local file: " + ex.getMessage());
        }
    }

    private String getExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        int idx = filename.lastIndexOf('.');
        return filename.substring(idx);
    }
}
