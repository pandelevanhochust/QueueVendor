package com.favorifoto.queue.config;

import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.security.SecuritySchemes;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.tags.Tag;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@SecuritySchemes({
        @SecurityScheme(name = "staffCookie", type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.COOKIE,
                paramName = "favori_staff",
                description = "Staff session. Created by POST /api/staff/login; the browser stores and sends it automatically."),
        @SecurityScheme(name = "managerCookie", type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.COOKIE,
                paramName = "favori_manager",
                description = "Manager session. Created by POST /api/manager/login (or /setup the first time). A manager can also call every staff endpoint.")
})
public class OpenApiConfig {
    @Bean
    OpenAPI favoriFotoOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Favori Foto Queue API")
                        .version("0.1.0")
                        .description("""
                                Queue and room management for Favori Foto.

                                **Signing in from this page:** call `POST /api/staff/login` (or `/api/manager/login`) with *Try it out*. \
                                The server answers with an HttpOnly cookie, and your browser sends it on every later request, \
                                so the protected endpoints below work straight away. (The padlock icons are informational: \
                                Swagger UI cannot set cookies itself.)

                                **Roles:** guests use only the `Guest` endpoints with the token from their QR link; staff use the `Board` \
                                endpoints; the manager can do everything and also manages rooms and staff accounts.

                                **Live board:** every change bumps `revision`. Poll `GET /api/state?since=<revision>`; it answers \
                                `{"unchanged": true}` until something changes.

                                Errors are always `{"code": "<ERROR_CODE>", "params": {}, "message": "<fallback>"}`."""))
                .tags(List.of(
                        new Tag().name("Staff login").description("Staff sign-in and session"),
                        new Tag().name("Board").description("The shared room board: read, poll, and atomic actions (book, start, finish, move, clock in/out)"),
                        new Tag().name("Guest").description("QR links and the guest's own page. No login; the token is the credential"),
                        new Tag().name("Manager").description("Manager sign-in, rooms, stored data, staff accounts"),
                        new Tag().name("System").description("Health check")));
    }
}
