package me.rexsystems.rexDoctor.text;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RedactorTest {

    @Test
    void hidesAddressesAndSecrets() {
        assertEquals("Bob[/<ip>:1234] logged in", Redactor.clean("Bob[/93.184.216.34:1234] logged in"));
        assertEquals("password: <hidden>", Redactor.clean("password: hunter2"));
        assertEquals("mysql://<hidden>@db/x", Redactor.clean("mysql://root:pw@db/x"));
        assertEquals("https://discord.com/api/webhooks/<hidden>", Redactor.clean("https://discord.com/api/webhooks/1/abc"));
        assertEquals("Bob issued server command: /login <hidden>", Redactor.clean("Bob issued server command: /login hunter2"));
    }

    @Test
    void keepsHarmlessText() {
        for (String text : new String[]{"127.0.0.1", "Foo-1.21.4.1-SNAPSHOT.jar", "12:30:05", "(using password: YES)",
                "a plugin with /register and /login."}) {
            assertEquals(text, Redactor.clean(text));
        }
    }
}
