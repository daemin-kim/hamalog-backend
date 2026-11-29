package com.Hamalog.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.domain.security.LoginHistory.DeviceType;
import com.Hamalog.security.DeviceNameParser.DeviceInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("기기 이름 파싱 (G-I3)")
class DeviceNameParserTest {

    @ParameterizedTest(name = "{2}")
    @CsvSource(delimiter = '|', value = {
        // 앱 (X-Client)
        "Hamalog/1 CFNetwork/1494.0.7 Darwin/23.4.0 | hamalog-app/1.0 (iOS) | iPhone · 하마로그 앱 | MOBILE",
        "okhttp/4.9.2 | hamalog-app/1.0 (Android) | Android · 하마로그 앱 | MOBILE",
        "Hamalog/1 CFNetwork/1494.0.7 Darwin/23.4.0 (iPad) | hamalog-app/1.2.3 (iOS) | iPad · 하마로그 앱 | TABLET",
        // X-Client 없는 예전 앱
        "Hamalog/1 CFNetwork/1494.0.7 Darwin/23.4.0 | | iPhone · 하마로그 앱 | MOBILE",
        "okhttp/4.9.2 | | Android · 하마로그 앱 | MOBILE",
        // 브라우저
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 | | Chrome · Mac | DESKTOP",
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1 | | Safari · iPhone | MOBILE",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 Edg/120.0.0.0 | | Edge · Windows | DESKTOP",
        "Mozilla/5.0 (Linux; Android 14; SM-S918N) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/23.0 Chrome/115.0.0.0 Mobile Safari/537.36 | | 삼성 인터넷 · Android | MOBILE",
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Whale/3.24.223.18 Safari/537.36 | | Whale · Windows | DESKTOP",
        "Mozilla/5.0 (iPad; CPU OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/120.0 Mobile/15E148 Safari/604.1 | | Chrome · iPad | TABLET",
        "Mozilla/5.0 (X11; Linux x86_64; rv:121.0) Gecko/20100101 Firefox/121.0 | | Firefox · Linux | DESKTOP",
        "Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 | | Chrome · Android | TABLET",
        // 웹으로 연 하마로그 앱 (X-Client ... (Web)) 은 브라우저로 본다
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 | hamalog-app/1.0 (Web) | Chrome · Mac | DESKTOP",
        "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1 | hamalog-app/1.0 (web) | Safari · iPhone | MOBILE",
    })
    void parse(String userAgent, String clientHeader, String expectedName, DeviceType expectedType) {
        DeviceInfo info = DeviceNameParser.parse(userAgent, clientHeader);

        assertThat(info.name()).isEqualTo(expectedName);
        assertThat(info.type()).isEqualTo(expectedType);
    }

    @Test
    @DisplayName("못 읽으면 \"알 수 없는 기기\"")
    void unknown() {
        assertThat(DeviceNameParser.parse(null, null).name()).isEqualTo("알 수 없는 기기");
        assertThat(DeviceNameParser.parse(null, null).type()).isEqualTo(DeviceType.UNKNOWN);
        assertThat(DeviceNameParser.parse("curl/8.4.0", null).name()).isEqualTo("알 수 없는 기기");
    }

    @Test
    @DisplayName("X-Client 플랫폼을 모르면 \"하마로그 앱\"")
    void unknownAppPlatform() {
        assertThat(DeviceNameParser.parse(null, "hamalog-app/1.0 (tvOS)").name()).isEqualTo("하마로그 앱");
    }
}
