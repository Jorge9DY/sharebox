package com.sharebox.sharebox_api;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

// app.jwt.secret no tiene valor por defecto (la app no arranca sin JWT_SECRET): el test aporta uno propio,
// válido solo para firmar tokens dentro de los tests.
@SpringBootTest(properties = "app.jwt.secret=test-only-secret-key-at-least-32-bytes-long")
class ShareboxApiApplicationTests {

	@Test
	void contextLoads() {
	}

}
