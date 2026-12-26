package com.irrigation.domain.model.valueobjects;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Email, telefone e senha da solicitação de acesso (Req 2.3). */
class AccountValueObjectsTest {

    @Test
    void emailIsTrimmedAndLowercased() {
        assertThat(EmailAddress.of("  Maria.Silva@Example.COM ").value()).isEqualTo("maria.silva@example.com");
    }

    @Test
    void emailNormalizationIsIdempotent() {
        EmailAddress once = EmailAddress.of(" A@B.com ");
        assertThat(EmailAddress.of(once.value())).isEqualTo(once);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "sem-arroba", "a@b", "@b.com", "a@.com", "a b@c.com", "a..b@c.com",
            ".a@c.com", "a.@c.com", "a@c..com", "a@-c.com", "a@@c.com"})
    void invalidEmailIsRejected(String raw) {
        assertThatThrownBy(() -> EmailAddress.of(raw)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emailAboveMaxLengthIsRejected() {
        String tooLong = "a".repeat(60) + "@" + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(63) + ".com";
        assertThat(tooLong.length()).isGreaterThan(EmailAddress.MAX_LENGTH);
        assertThatThrownBy(() -> EmailAddress.of(tooLong)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nullEmailIsRejected() {
        assertThatThrownBy(() -> EmailAddress.of(null)).isInstanceOf(NullPointerException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"(11) 91234-5678", "11912345678", "+55 11 91234-5678", "+5511912345678", "5511912345678"})
    void mobilePhoneIsStoredAsElevenDigits(String raw) {
        assertThat(PhoneNumber.of(raw).digits()).isEqualTo("11912345678");
    }

    @ParameterizedTest
    @ValueSource(strings = {"(11) 3234-5678", "1132345678", "+55 11 3234-5678", "551132345678"})
    void landlinePhoneIsStoredAsTenDigits(String raw) {
        assertThat(PhoneNumber.of(raw).digits()).isEqualTo("1132345678");
    }

    @Test
    void ddd55WithoutCountryCodeIsKept() {
        assertThat(PhoneNumber.of("55 91234-5678").digits()).isEqualTo("55912345678");
        assertThat(PhoneNumber.of("5532345678").digits()).isEqualTo("5532345678");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "123", "123456789", "123456789012345", "abcdefghij", "+1 415 555 2671 99"})
    void invalidPhoneIsRejected(String raw) {
        assertThatThrownBy(() -> PhoneNumber.of(raw)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void passwordLimitsAreCountedInUtf8Bytes() {
        assertThat(PasswordPolicy.isValid("1234567")).isFalse();
        assertThat(PasswordPolicy.isValid("12345678")).isTrue();
        assertThat(PasswordPolicy.isValid("a".repeat(72))).isTrue();
        assertThat(PasswordPolicy.isValid("a".repeat(73))).isFalse();
        // 36 caracteres de 2 bytes = 72 bytes; 37 = 74 bytes
        assertThat(PasswordPolicy.isValid("é".repeat(36))).isTrue();
        assertThat(PasswordPolicy.isValid("é".repeat(37))).isFalse();
        assertThat(PasswordPolicy.isValid(null)).isFalse();
    }

    @Test
    void passwordErrorMessageDoesNotRepeatThePassword() {
        assertThatThrownBy(() -> PasswordPolicy.requireValid("curta"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining("curta");
    }
}
