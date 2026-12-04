package com.fleetstream.hotpath;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * PostgreSQL bağlantısının tek kurulduğu yer: kural poll'u (FR-09) ve Alert yazımı (H-01)
 * aynı veritabanına bağlanıyor.
 *
 * <p>Kimlik bilgisinin kodda varsayılan değeri <b>yok</b> ve job graph'ında taşınmıyor:
 * env yalnızca operator'ün çalıştığı TaskManager'da okunur (deploy/local/compose.yaml).
 */
final class Pg {

    private Pg() {
    }

    static Connection connect() throws SQLException {
        String url = System.getenv().getOrDefault("PG_URL", "jdbc:postgresql://postgres:5432/fleetstream");
        return DriverManager.getConnection(url, required("PG_USER"), required("PG_PASSWORD"));
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " ortam değişkeni tanımlı değil");
        }
        return value;
    }
}
