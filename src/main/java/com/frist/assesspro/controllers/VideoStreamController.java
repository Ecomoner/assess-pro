package com.frist.assesspro.controllers;

import com.frist.assesspro.config.MinioProperties;
import com.frist.assesspro.entity.Material;
import com.frist.assesspro.service.MaterialService;
import com.frist.assesspro.service.TestPassingService;
import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.StatObjectArgs;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Controller
@RequiredArgsConstructor
public class VideoStreamController {

    private static final int STREAM_BUFFER_SIZE = 64 * 1024;
    private static final long MAX_RANGE_SIZE = 1024L * 1024L;
    private static final Pattern SINGLE_RANGE = Pattern.compile("bytes=(\\d*)-(\\d*)");

    private final MaterialService materialService;
    private final MinioClient minioClient;
    private final MinioProperties minioProperties;
    private final TestPassingService testPassingService;

    @GetMapping("/materials/video/{materialId}")
    public ResponseEntity<StreamingResponseBody> streamVideo(
            @PathVariable Long materialId,
            @RequestHeader(value = "Range", required = false) String rangeHeader,
            @AuthenticationPrincipal UserDetails userDetails) throws Exception {

        if (userDetails == null || testPassingService.hasActiveAttempt(userDetails.getUsername())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        Material material = materialService.getViewableMaterial(materialId);
        if (material.getType() != Material.MaterialType.VIDEO_FILE) {
            return ResponseEntity.notFound().build();
        }

        String bucket = minioProperties.getBucketName();
        String objectKey = material.getObjectKey();
        long fileSize = minioClient.statObject(
                StatObjectArgs.builder().bucket(bucket).object(objectKey).build()).size();
        String contentType = material.getContentType() != null
                ? material.getContentType()
                : MediaType.APPLICATION_OCTET_STREAM_VALUE;

        long start = 0;
        long end = fileSize - 1;
        boolean partial = rangeHeader != null;

        if (partial) {
            Matcher matcher = SINGLE_RANGE.matcher(rangeHeader.trim());
            if (!matcher.matches() || fileSize == 0) {
                return rangeNotSatisfiable(fileSize);
            }

            String startPart = matcher.group(1);
            String endPart = matcher.group(2);
            if (startPart.isEmpty() && endPart.isEmpty()) {
                return rangeNotSatisfiable(fileSize);
            }

            try {
                if (startPart.isEmpty()) {
                    long suffixLength = Long.parseLong(endPart);
                    if (suffixLength <= 0) return rangeNotSatisfiable(fileSize);
                    start = Math.max(0, fileSize - suffixLength);
                } else {
                    start = Long.parseLong(startPart);
                    if (!endPart.isEmpty()) end = Long.parseLong(endPart);
                }
            } catch (NumberFormatException e) {
                return rangeNotSatisfiable(fileSize);
            }

            if (start >= fileSize || end < start) return rangeNotSatisfiable(fileSize);
            end = Math.min(end, fileSize - 1);
            if (end - start + 1 > MAX_RANGE_SIZE) {
                end = start + MAX_RANGE_SIZE - 1;
            }
        }

        long offset = start;
        long length = end - start + 1;
        StreamingResponseBody body = output -> streamObject(bucket, objectKey, offset, length, output);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(contentType));
        headers.setContentLength(length);
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set(HttpHeaders.CACHE_CONTROL, "private, no-store");
        if (partial) headers.set(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + fileSize);

        return new ResponseEntity<>(body, headers,
                partial ? HttpStatus.PARTIAL_CONTENT : HttpStatus.OK);
    }

    private ResponseEntity<StreamingResponseBody> rangeNotSatisfiable(long fileSize) {
        return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                .header(HttpHeaders.CONTENT_RANGE, "bytes */" + fileSize)
                .build();
    }

    private void streamObject(String bucket, String objectKey, long offset, long length,
                              OutputStream output) throws java.io.IOException {
        GetObjectArgs args = GetObjectArgs.builder()
                .bucket(bucket)
                .object(objectKey)
                .offset(offset)
                .length(length)
                .build();
        try (InputStream input = minioClient.getObject(args)) {
            byte[] buffer = new byte[STREAM_BUFFER_SIZE];
            long remaining = length;
            int read;
            while (remaining > 0 && (read = input.read(buffer, 0,
                    (int) Math.min(buffer.length, remaining))) != -1) {
                output.write(buffer, 0, read);
                remaining -= read;
            }
        } catch (Exception e) {
            if (e instanceof java.io.IOException io) throw io;
            throw new java.io.IOException("Не удалось передать видео", e);
        }
    }
}
