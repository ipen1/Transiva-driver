package com.transiva.app;

import org.junit.Test;
import java.io.IOException;
import java.net.HttpURLConnection;
import static org.junit.Assert.*;

/** No network request: inspect connection configuration before connecting. */
public class PublicMapTileTransportTest {
    @Test public void publicSourcesDoNotReceiveSessionHeaders() throws IOException {
        for (String url : new String[] {
                "https://tiles.openfreemap.org/planet/latest/14/1/2.pbf",
                "https://transiva.my.id/server/premium_building_tiles/light/17/1/2.png"
        }) {
            HttpURLConnection connection = DriverHttpTransport.openPublicMapTile(url);
            try {
                assertFalse(connection.getInstanceFollowRedirects());
                for (String name : connection.getRequestProperties().keySet()) {
                    assertFalse("Authorization".equalsIgnoreCase(name));
                    assertFalse("X-Device-UUID".equalsIgnoreCase(name));
                    assertFalse("X-App-Scope".equalsIgnoreCase(name));
                }
            } finally {
                connection.disconnect();
            }
        }
    }

    @Test public void unapprovedSourcesAreRejected() {
        for (String url : new String[] {
                "http://tiles.openfreemap.org/planet/latest/14/1/2.pbf",
                "https://tiles.openfreemap.org.example.com/planet/latest/14/1/2.pbf",
                "https://transiva.my.id/server/login.php",
                "https://user@tiles.openfreemap.org/planet/latest/14/1/2.pbf",
                "https://tiles.openfreemap.org:8443/planet/latest/14/1/2.pbf"
        }) {
            try {
                DriverHttpTransport.openPublicMapTile(url);
                fail("Unapproved tile URL accepted");
            } catch (IOException expected) {
                assertEquals("Unapproved public map tile URL", expected.getMessage());
            }
        }
    }
}
