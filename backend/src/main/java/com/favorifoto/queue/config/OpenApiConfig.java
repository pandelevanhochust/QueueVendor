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
        @SecurityScheme(name = "sessionCookie", type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.COOKIE,
                paramName = "favori_session",
                description = "Unified Studio session cookie created by POST /api/auth/signup or POST /api/auth/login. Scopes every request to the account's Studio and role.")
})
public class OpenApiConfig {
    @Bean
    OpenAPI favoriFotoOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Favori Foto Queue API")
                        .version("2.0.0")
                        .description("""
                                Multi-studio queue and operations API for Favori Foto.

                                **Authentication:** Register a new Studio via `POST /api/auth/signup` or sign in via `POST /api/auth/login`. \
                                The server responds with an `HttpOnly` `favori_session` cookie used across all authenticated endpoints.

                                **Roles:** `OWNER_ADMIN` (full Studio authority + Co-Admin management), `CO_ADMIN` (operational admin + Staff management), \
                                `STAFF` (queue operations), and public `Guest` QR links.

                                Errors always follow `{"code": "<ERROR_CODE>", "params": {}, "message": "<fallback>"}`."""))
                .tags(List.of(
                        new Tag().name("Auth").description("Studio Sign-Up, Unified Login, session inspection, logout, and password change"),
                        new Tag().name("Team").description("Studio-scoped Owner Admin / Co-Admin / Staff team management"),
                        new Tag().name("Studio & Operating Day").description("Studio settings, Operating Hours, GMT+7 Operating Days, and Studio deletion"),
                        new Tag().name("Rooms").description("Flat Studio Rooms management (create, edit, reorder, archive, restore, delete)"),
                        new Tag().name("Queue Board").description("Live Queue Board, chained Bookings, and Session lifecycle operations"),
                        new Tag().name("Online Booking").description("Booking Link settings, online payment, Packages, and Room Themes with preview images"),
                        new Tag().name("Guest Booking").description("Public self-booking through a Studio Booking Link; no login"),
                        new Tag().name("Guest QR").description("Reusable Booking QR Links and public Guest queue status"),
                        new Tag().name("Shifts & Tasks").description("GMT+7 Staff Shifts, assignable Studio Tasks, and colored Task Tags"),
                        new Tag().name("Guests & Reports").description("Unified Guests & Feedback directory and Admin Daily Reports with CSV export"),
                        new Tag().name("System").description("Health check")));
    }
}
