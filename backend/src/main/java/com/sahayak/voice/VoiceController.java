package com.sahayak.voice;

import com.sahayak.auth.AuthenticatedUser;
import com.sahayak.common.RateLimiter;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Map;

/** Speech-to-text for voice mode: short audio clips in, text out. */
@RestController
@RequestMapping("/api/voice")
public class VoiceController {

    private static final long MAX_AUDIO_BYTES = 15L * 1024 * 1024;

    private final TranscriptionService transcriptionService;
    private final RateLimiter rateLimiter;

    public VoiceController(TranscriptionService transcriptionService, RateLimiter rateLimiter) {
        this.transcriptionService = transcriptionService;
        this.rateLimiter = rateLimiter;
    }

    /** Whether server-side transcription works for THIS user (any Groq key). */
    @GetMapping("/capability")
    public Map<String, Boolean> capability(Authentication authentication) {
        Long userId = AuthenticatedUser.from(authentication).id();
        return Map.of("available", transcriptionService.availableFor(userId));
    }

    @PostMapping("/transcribe")
    public Map<String, String> transcribe(@RequestParam("file") MultipartFile file,
                                          @RequestParam(value = "language", required = false) String language,
                                          Authentication authentication) {
        Long userId = AuthenticatedUser.from(authentication).id();
        if (!rateLimiter.allow(userId)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many voice requests — wait a minute and try again.");
        }
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No audio received.");
        }
        if (file.getSize() > MAX_AUDIO_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The audio clip is too large.");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not read the audio.");
        }
        // Filename extension tells Whisper the container; default to webm (Chrome/Firefox).
        String original = file.getOriginalFilename();
        String filename = original != null && original.matches("[\\w.-]{1,64}\\.(webm|mp4|m4a|ogg|wav|mp3)")
                ? original
                : "audio.webm";
        return Map.of("text", transcriptionService.transcribe(userId, bytes, filename, language));
    }
}
