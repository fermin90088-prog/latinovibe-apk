package app.latinovibe.tv;

import android.app.Application;
import android.webkit.CookieManager;

import java.io.IOException;
import java.net.CookieHandler;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** El reproductor nativo usa la misma sesion (inicio de sesion) que la web de la app, solo para su propio dominio. */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CookieHandler.setDefault(new CookieHandler() {
            @Override
            public Map<String, List<String>> get(URI uri, Map<String, List<String>> requestHeaders) throws IOException {
                try {
                    String ck = CookieManager.getInstance().getCookie(uri.toString());
                    if (ck != null && !ck.isEmpty()) {
                        return Collections.singletonMap("Cookie", Collections.singletonList(ck));
                    }
                } catch (Exception ignored) {
                }
                return Collections.emptyMap();
            }

            @Override
            public void put(URI uri, Map<String, List<String>> responseHeaders) throws IOException {
            }
        });
    }
}
