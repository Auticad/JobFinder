package com.jobfinder.settings;

import com.jobfinder.security.JwtProperties;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretCipherContextTest {

    private final SecretCipher cipher = new SecretCipher("", new JwtProperties("un-segreto-di-prova-lungo-almeno-32-caratteri", 30));

    @Test
    void siDecifraSoloConLoStessoContesto() {
        byte[] plain = "contenuto riservato".getBytes(StandardCharsets.UTF_8);
        byte[] enc = cipher.encryptBytes(plain, "cv:1:10:file");
        assertThat(cipher.decryptBytes(enc, "cv:1:10:file")).isEqualTo(plain);
        // la stessa riga copiata su un altro CV o un altro utente non si decifra
        assertThatThrownBy(() -> cipher.decryptBytes(enc, "cv:1:11:file")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decryptBytes(enc, "cv:2:10:file")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void unDatoAlteratoNonSiDecifra() {
        byte[] enc = cipher.encryptBytes("abc".getBytes(StandardCharsets.UTF_8), "ctx");
        byte[] tampered = Arrays.copyOf(enc, enc.length);
        tampered[tampered.length - 1] ^= 1;
        assertThatThrownBy(() -> cipher.decryptBytes(tampered, "ctx")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void ilTestoCifratoNonContieneIlChiaro_EOgniCifraturaEDiversa() {
        String a = cipher.encryptText("Mario Rossi, Java", "t");
        String b = cipher.encryptText("Mario Rossi, Java", "t");
        assertThat(a).startsWith("v2:").doesNotContain("Mario").isNotEqualTo(b);
        assertThat(cipher.decryptText(a, "t")).isEqualTo("Mario Rossi, Java");
        assertThatThrownBy(() -> cipher.decryptText(a, "altro")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void ilFormatoVecchioNonSiConfondeConIlNuovo() {
        String legacy = cipher.encrypt("segreto");
        assertThatThrownBy(() -> cipher.decryptText(legacy, "t")).isInstanceOf(IllegalStateException.class);
    }
}
