package com.jobfinder.engine.site;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RobotsTxtTest {

    @Test
    void applicaLaRegolaPiuSpecifica() {
        RobotsTxt.Rules rules = RobotsTxt.parse("""
                User-agent: *
                Disallow: /cerca
                Allow: /cerca/offerte
                Disallow: /*.pdf$
                """);
        assertThat(RobotsTxt.allowed(rules, "/lavora-con-noi")).isTrue();
        assertThat(RobotsTxt.allowed(rules, "/cerca?q=java")).isFalse();
        assertThat(RobotsTxt.allowed(rules, "/cerca/offerte/123")).isTrue();
        assertThat(RobotsTxt.allowed(rules, "/doc/bando.pdf")).isFalse();
        assertThat(RobotsTxt.allowed(rules, "/doc/bando.pdf?x=1")).isTrue();
    }

    @Test
    void ilGruppoDedicatoAJobFinderVinceSuQuelloGenerico() {
        RobotsTxt.Rules rules = RobotsTxt.parse("""
                User-agent: *
                Disallow:

                User-agent: JobFinder
                Disallow: /
                """);
        assertThat(RobotsTxt.allowed(rules, "/offerte")).isFalse();
    }

    @Test
    void disallowVuotoNonVietaNulla() {
        assertThat(RobotsTxt.allowed(RobotsTxt.parse("User-agent: *\nDisallow:\n"), "/qualunque")).isTrue();
        assertThat(RobotsTxt.allowed(RobotsTxt.Rules.DISALLOW_ALL, "/")).isFalse();
    }
}
