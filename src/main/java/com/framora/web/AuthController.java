package com.framora.web;

import com.framora.security.FramoraPrincipal;
import com.framora.service.AuthService;
import com.framora.web.dto.Dtos.AuthResponse;
import com.framora.web.dto.Dtos.LoginRequest;
import com.framora.web.dto.Dtos.RegisterRequest;
import com.framora.web.dto.Dtos.SessionResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** FR-1, FR-2. */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService auth;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return auth.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return auth.login(request);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@AuthenticationPrincipal FramoraPrincipal caller) {
        auth.logout(caller);
    }

    /** Sliding session: call it now and then while the editor is active. */
    @PostMapping("/refresh")
    public AuthResponse refresh(@AuthenticationPrincipal FramoraPrincipal caller) {
        return auth.refresh(caller);
    }

    /** Who am I? Works for editors (Bearer token) and for clients (X-Review-Token). */
    @GetMapping("/session")
    public SessionResponse session(@AuthenticationPrincipal FramoraPrincipal caller) {
        return auth.session(caller);
    }
}
