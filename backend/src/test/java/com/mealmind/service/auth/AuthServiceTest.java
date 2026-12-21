package com.mealmind.service.auth;

import com.mealmind.dto.auth.CredentialsRequest;
import com.mealmind.entity.AppUserRow;
import com.mealmind.exception.ConflictException;
import com.mealmind.exception.MealException;
import com.mealmind.exception.UnauthorizedException;
import com.mealmind.mapper.AppUserMapper;
import com.mealmind.security.AccessTokenService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private static final String PASSWORD = "fake-password-1";

    private final AppUserMapper mapper = mock(AppUserMapper.class);
    private final AccessTokenService tokens = mock(AccessTokenService.class);
    // the lowest cost BCrypt allows: same algorithm, faster tests
    private final PasswordEncoder encoder = spy(new BCryptPasswordEncoder(4));
    private final AuthService service = new AuthService(mapper, encoder, tokens);

    private static CredentialsRequest credentials(String email, String password) {
        return new CredentialsRequest(email, password);
    }

    private AppUserRow stored(String password) {
        AppUserRow row = new AppUserRow();
        row.setId(7L);
        row.setEmail("ann@example.com");
        row.setPasswordHash(password == null ? null : encoder.encode(password));
        return row;
    }

    @Test
    void registerStoresANormalizedEmailAndABcryptHash() {
        when(mapper.create(any())).thenAnswer(call -> {
            call.getArgument(0, AppUserRow.class).setId(7L);
            return 1;
        });

        var user = service.register(credentials("  Ann@Example.COM ", PASSWORD));

        ArgumentCaptor<AppUserRow> row = ArgumentCaptor.forClass(AppUserRow.class);
        verify(mapper).create(row.capture());
        assertThat(row.getValue().getEmail()).isEqualTo("ann@example.com");
        assertThat(row.getValue().getPasswordHash()).startsWith("$2a$").doesNotContain(PASSWORD);
        assertThat(encoder.matches(PASSWORD, row.getValue().getPasswordHash())).isTrue();
        assertThat(user.id()).isEqualTo(7L);
        assertThat(user.email()).isEqualTo("ann@example.com");
    }

    @Test
    void aTakenEmailIsAConflict() {
        when(mapper.create(any())).thenThrow(new DuplicateKeyException("uk_app_user_email"));

        assertThatThrownBy(() -> service.register(credentials("ann@example.com", PASSWORD)))
                .isInstanceOf(ConflictException.class).hasMessage("This email is already registered");
    }

    @Test
    void invalidEmailsAreRejectedBeforeAnythingIsStored() {
        for (String email : new String[]{null, "", "   ", "ann", "ann@", "@example.com", "ann@example", "a b@example.com",
                "ann@@example.com", "ann@example..com", "a".repeat(250) + "@example.com"}) {
            assertThatThrownBy(() -> service.register(credentials(email, PASSWORD))).as(email)
                    .isInstanceOf(MealException.class).hasMessageContaining("email");
        }
        verifyNoInteractions(mapper);
    }

    @Test
    void passwordLengthIsCheckedAtBothEndsAndTheMessageNeverRepeatsThePassword() {
        assertThatThrownBy(() -> service.register(credentials("ann@example.com", null)))
                .isInstanceOf(MealException.class).hasMessageContaining("password");
        assertThatThrownBy(() -> service.register(credentials("ann@example.com", "ninechars")))
                .isInstanceOf(MealException.class).hasMessageContaining("at least 10")
                .hasMessageNotContaining("ninechars");
        // 25 characters, but 75 bytes in UTF-8: BCrypt would silently ignore the end
        assertThatThrownBy(() -> service.register(credentials("ann@example.com", "\u996d".repeat(25))))
                .isInstanceOf(MealException.class).hasMessageContaining("72 bytes");
        verifyNoInteractions(mapper);

        service.register(credentials("ann@example.com", "tenchars10"));
        service.register(credentials("bob@example.com", "x".repeat(72)));
        verify(mapper, times(2)).create(any());
    }

    @Test
    void loginReturnsATokenForTheStoredUser() {
        AppUserRow ann = stored(PASSWORD);
        when(mapper.findByEmail("ann@example.com")).thenReturn(ann);
        when(tokens.issue(7L)).thenReturn("fake-token");

        var response = service.login(credentials(" ANN@example.com", PASSWORD));

        assertThat(response.accessToken()).isEqualTo("fake-token");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(3600);
    }

    @Test
    void everyFailedLoginLooksTheSameAndDoesTheSameBcryptWork() {
        AppUserRow ann = stored(PASSWORD);
        AppUserRow legacy = stored(null);
        when(mapper.findByEmail("ann@example.com")).thenReturn(ann);
        when(mapper.findByEmail("legacy@example.com")).thenReturn(legacy);

        assertRefused("ann@example.com", "wrong-password");
        assertRefused("nobody@example.com", PASSWORD);
        assertRefused("legacy@example.com", PASSWORD);
        // the text whose hash stands in for a missing user must not open anything either
        assertRefused("nobody@example.com", "compared-when-there-is-no-such-user");
        assertRefused("legacy@example.com", "compared-when-there-is-no-such-user");

        verify(encoder, times(5)).matches(anyString(), anyString());
        verifyNoInteractions(tokens);
    }

    private void assertRefused(String email, String password) {
        assertThatThrownBy(() -> service.login(credentials(email, password)))
                .isInstanceOf(UnauthorizedException.class).hasMessage("Email or password is incorrect");
        verify(encoder, atLeastOnce()).matches(eq(password), anyString());
    }

    @Test
    void loginWithoutEmailOrPasswordIsABadRequest() {
        assertThatThrownBy(() -> service.login(credentials(null, PASSWORD))).isInstanceOf(MealException.class);
        assertThatThrownBy(() -> service.login(credentials("ann@example.com", null))).isInstanceOf(MealException.class);
    }

    @Test
    void currentUserIsLoadedAndAMissingAccountCountsAsLoggedOut() {
        AppUserRow ann = stored(PASSWORD);
        when(mapper.findById(7L)).thenReturn(ann);

        assertThat(service.currentUser(7L).email()).isEqualTo("ann@example.com");
        assertThatThrownBy(() -> service.currentUser(8L)).isInstanceOf(UnauthorizedException.class);
    }
}
