package pa.tramites.portal.config;

import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.core.jackson.TypeNameResolver;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

/** Contrato OpenAPI (springdoc): sesion por cookie + cabecera CSRF en las escrituras. */
@Configuration
public class OpenApiConfig {

    private static final String PROBLEMA = "Problema";

    @Bean
    OpenAPI contratoApi() {
        Schema<?> campo = new ObjectSchema().addProperty("campo", new StringSchema())
                .addProperty("mensaje", new StringSchema());
        Schema<?> problema = new ObjectSchema()
                .addProperty("type", new StringSchema())
                .addProperty("title", new StringSchema())
                .addProperty("status", new IntegerSchema())
                .addProperty("detail", new StringSchema().description("Mensaje para la persona usuaria"))
                .addProperty("codigo", new StringSchema().description("Código estable para el cliente de la API"))
                .addProperty("campos", new ArraySchema().items(campo))
                .addProperty("correlacion", new StringSchema().description("Identificador para soporte"));
        return new OpenAPI()
                .info(new Info()
                        .title("Plataforma de Trámites Migratorios — API")
                        .version("S10")
                        .description("Autenticación por sesión (cookie TM_SESION, HttpOnly) con segundo factor "
                                + "obligatorio. Las escrituras exigen la cabecera X-XSRF-TOKEN con el valor de la cookie "
                                + "XSRF-TOKEN (GET /api/v1/auth/csrf). Errores en RFC 7807 con 'codigo' estable. Cada "
                                + "operación indica sus entradas, permisos (x-permisos, x-roles), errores (x-errores) y "
                                + "efecto en los estados (x-estados). La plataforma no envía nada al SNM."))
                .components(new Components()
                        .addSchemas(PROBLEMA, problema)
                        .addSecuritySchemes("sesion", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.COOKIE)
                                .name("TM_SESION")))
                .addSecurityItem(new SecurityRequirement().addList("sesion"));
    }

    /**
     * Nombre de cada esquema con la clase que lo contiene. Varios controladores tienen un registro con el mismo nombre
     * ({@code AltaRequest}) y, con solo el nombre simple, uno pisaba al otro: el contrato describia entradas ajenas.
     */
    @Bean
    ModelResolver nombresDeEsquemaSinChoques() {
        return new ModelResolver(Json.mapper(), new TypeNameResolver() {
            @Override
            protected String getNameOfClass(Class<?> clase) {
                Class<?> contenedora = clase.getEnclosingClass();
                return contenedora == null ? super.getNameOfClass(clase)
                        : contenedora.getSimpleName() + "_" + super.getNameOfClass(clase);
            }
        });
    }

    @Bean
    ContratoApi contratoPorOperacion() {
        return new ContratoApi();
    }

    @Bean
    OperationCustomizer detalleContractual(ContratoApi contrato) {
        return (operacion, metodo) -> {
            ContratoApi.Operacion c = contrato.de(metodo);
            operacion.setDescription("**Permisos:** " + c.permisos() + "\n\n**Estados:** " + c.estados());
            operacion.addExtension("x-permisos", c.permisos());
            operacion.addExtension("x-roles", c.roles());
            operacion.addExtension("x-estados", c.estados());

            ApiResponses respuestas = operacion.getResponses() == null ? new ApiResponses() : operacion.getResponses();
            if (c.exito() != null) {
                ApiResponse ok = respuestas.remove("200");
                String codigo = String.valueOf(c.exito());
                if (!respuestas.containsKey(codigo)) {
                    respuestas.addApiResponse(codigo, ok == null ? new ApiResponse() : ok);
                }
                respuestas.get(codigo).setDescription(HttpStatus.valueOf(c.exito()).getReasonPhrase());
            }
            Map<Integer, List<String>> porEstado = new TreeMap<>();
            List<Map<String, Object>> lista = new ArrayList<>();
            c.errores().forEach((codigo, estados) -> estados.forEach(estado -> {
                porEstado.computeIfAbsent(estado, e -> new ArrayList<>()).add(codigo);
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("codigo", codigo);
                e.put("estado", estado);
                lista.add(e);
            }));
            porEstado.forEach((estado, codigos) -> respuestas.addApiResponse(String.valueOf(estado), new ApiResponse()
                    .description(String.join(", ", codigos))
                    .content(new Content().addMediaType("application/problem+json",
                            new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + PROBLEMA))))));
            operacion.setResponses(respuestas);
            operacion.addExtension("x-errores", lista);
            return operacion;
        };
    }
}
