package com.jobfinder.account;

import com.jobfinder.common.ApiException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class PasswordPolicyTest {

    @Test
    void accettaUnaPasswordValida() {
        assertThatCode(() -> PasswordPolicy.check("Segreta2030", "mario")).doesNotThrowAnyException();
    }

    @Test
    void rifiutaLePasswordDeboli() {
        assertThatThrownBy(() -> PasswordPolicy.check("ab1", "mario")).isInstanceOf(ApiException.class)
                .hasMessageContaining("almeno 8");
        assertThatThrownBy(() -> PasswordPolicy.check("solamente", "mario")).hasMessageContaining("lettera e una cifra");
        assertThatThrownBy(() -> PasswordPolicy.check("12345678", "mario")).hasMessageContaining("lettera e una cifra");
        assertThatThrownBy(() -> PasswordPolicy.check("x1".repeat(51), "mario")).hasMessageContaining("100");
        assertThatThrownBy(() -> PasswordPolicy.check("Mario2030", "mario2030")).hasMessageContaining("username");
        assertThatThrownBy(() -> PasswordPolicy.check(null, "mario")).isInstanceOf(ApiException.class);
    }

    @Test
    void lePasswordTemporaneeRispettanoLeRegole() {
        for (int i = 0; i < 200; i++) {
            String p = PasswordPolicy.temporary();
            assertThat(p).matches("[A-Za-z]{2}[2-9][A-Za-z](-[A-Za-z]{2}[2-9][A-Za-z]){2}");
            assertThat(p).doesNotContainPattern("[0O1lI]");
            assertThatCode(() -> PasswordPolicy.check(p, "utente")).doesNotThrowAnyException();
        }
    }
}
