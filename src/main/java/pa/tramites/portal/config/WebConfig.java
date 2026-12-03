package pa.tramites.portal.config;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Entrega del frontend compilado por Vite (classpath:/static):
 * paginas de acceso por ruta limpia, fallback del router propio bajo /app/** y cache largo
 * solo para /assets/* (nombres con hash).
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /** Rutas limpias del frontend (mismo mapeo que frontend/vite.config.js): cada una entrega su HTML. */
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/app").setViewName("forward:/app/index.html");
        registry.addViewController("/app/").setViewName("forward:/app/index.html");
        for (String pagina : new String[] {"login", "recuperar", "alcance"}) {
            registry.addViewController("/" + pagina).setViewName("forward:/" + pagina + ".html");
            registry.addViewController("/" + pagina + "/").setViewName("forward:/" + pagina + ".html");
        }
        // /invitacion/{token}: el token lo lee el frontend desde la URL; el HTML es siempre el mismo.
        registry.addViewController("/invitacion").setViewName("forward:/invitacion.html");
        registry.addViewController("/invitacion/**").setViewName("forward:/invitacion.html");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // s-maxage: el CDN de Vercel solo guarda respuestas del contenedor con s-maxage (lo retira antes del navegador).
        registry.addResourceHandler("/assets/**")
                .addResourceLocations("classpath:/static/assets/")
                .setCacheControl(CacheControl.maxAge(365, TimeUnit.DAYS).sMaxAge(365, TimeUnit.DAYS)
                        .cachePublic().immutable());

        // Fuentes y marca no llevan hash en el nombre: cache largo pero revalidable (no immutable).
        registry.addResourceHandler("/fonts/**")
                .addResourceLocations("classpath:/static/fonts/")
                .setCacheControl(CacheControl.maxAge(30, TimeUnit.DAYS).sMaxAge(30, TimeUnit.DAYS).cachePublic());
        registry.addResourceHandler("/brand/**")
                .addResourceLocations("classpath:/static/brand/")
                .setCacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).sMaxAge(7, TimeUnit.DAYS).cachePublic());

        registry.addResourceHandler("/app/**")
                .addResourceLocations("classpath:/static/app/")
                .setCacheControl(CacheControl.noCache())
                .resourceChain(true)
                .addResolver(new FallbackAppResolver());
    }

    /** Rutas del portal sin extension (p. ej. /app/clientes/123) devuelven el shell /app/index.html. */
    static final class FallbackAppResolver extends PathResourceResolver {
        @Override
        protected Resource getResource(String resourcePath, Resource location) throws IOException {
            Resource directo = super.getResource(resourcePath, location);
            if (directo != null) {
                return directo;
            }
            if (resourcePath.contains(".") || resourcePath.startsWith("assets/")) {
                return null; // archivo inexistente: 404 real, no HTML
            }
            return super.getResource("index.html", location);
        }
    }
}
