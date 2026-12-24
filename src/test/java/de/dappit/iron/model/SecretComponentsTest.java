// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The shared redacting {@code toString}, and the records of this module that carry a secret. */
class SecretComponentsTest {

    private static final String VALUE = "test-only-value-never-printed";

    private record Login(String username, String password, String tokenUri, String publicJwk, Object signer) {
        @Override
        public String toString() {
            return SecretComponents.redacted(this, "signer");
        }
    }

    @Test
    void aSecretIsReplaced_anAbsentOneStaysVisible_andEverythingElseReadsAsTheGeneratedToString() {
        assertThat(new Login("etl", VALUE, "https://kc.example.test/token", "{}", VALUE))
                .hasToString("Login[username=etl, password=***, tokenUri=https://kc.example.test/token, publicJwk={}, signer=***]");
        assertThat(new Login("etl", null, null, null, null))
                .hasToString("Login[username=etl, password=null, tokenUri=null, publicJwk=null, signer=null]");
    }

    private record Invitation(String email, String invite) {
        @Override
        public String toString() {
            return SecretComponents.redacted(this);
        }
    }

    private record WalletAnswer(String requestId, String responseCode) {
        @Override
        public String toString() {
            return SecretComponents.redacted(this);
        }
    }

    private record Settings(String id, Object fields, List<?> further) {
        @Override
        public String toString() {
            return SecretComponents.redacted(this);
        }
    }

    /** A map is read like a record: its keys name what they hold, at any depth, and however a key writes its words. */
    @Test
    void aMapLosesTheValuesItsKeysCallSecret_andKeepsItsKeysAndEverythingElse() {
        java.util.Map<String, Object> fields = new java.util.LinkedHashMap<>();
        fields.put("endpoint", "https://etl:" + VALUE + "@store.example.test");
        fields.put("secretKey", VALUE);
        fields.put("token", null);
        fields.put("s3.secret-access-key", VALUE);
        fields.put("private_key", VALUE);
        fields.put("API KEY", VALUE);
        fields.put("sign-in", java.util.Map.of("password", VALUE));
        fields.put("others", List.of(java.util.Map.of("clientSecret", VALUE), "https://b:" + VALUE + "@h", 7));

        assertThat(new Settings("a", fields, List.of(java.util.Map.of("invite", VALUE)))).hasToString("Settings[id=a, "
                + "fields={endpoint=https://etl:***@store.example.test, secretKey=***, token=null, s3.secret-access-key=***, private_key=***, "
                + "API KEY=***, sign-in={password=***}, others=[{clientSecret=***}, https://b:***@h, 7]}, further=[{invite=***}]]");
        assertThat(new Settings("a", java.util.Map.of(), List.of())).hasToString("Settings[id=a, fields={}, further=[]]");
    }

    /** A map in an {@code Optional} or an entry is read as one in a list; an array prints as what it is, without what it holds. */
    @Test
    void aMapInAnOptionalOrAnEntryLosesItsSecretsToo_andAnArrayPrintsNothingItHolds() {
        java.util.Map<String, String> held = java.util.Map.of("password", VALUE);
        List<Object> further = java.util.Arrays.asList(java.util.Optional.of(held), java.util.Optional.empty(), java.util.Map.entry("store", held),
                java.util.Map.entry("token", VALUE), java.util.Map.entry("size", 7), new java.util.AbstractMap.SimpleEntry<>("token", null));

        assertThat(new Settings("a", java.util.Optional.of("https://etl:" + VALUE + "@h"), further)).hasToString("Settings[id=a, "
                + "fields=Optional[https://etl:***@h], further=[Optional[{password=***}], Optional.empty, store={password=***}, token=***, size=7, "
                + "token=null]]");
        assertThat(new Settings("a", new Object[] {held}, List.of()).toString()).startsWith("Settings[id=a, fields=[Ljava.lang.Object;@")
                .doesNotContain(VALUE);
    }

    /** An Iceberg REST catalog takes id and secret in one value under the key {@code credential}; a record's component of that name is a record of its own. */
    @Test
    void aMapsKeyNamedCredentialIsASecret_andARecordsComponentOfThatNameIsNot() {
        java.util.Map<String, Object> fields = new java.util.LinkedHashMap<>();
        fields.put("credential", "id:" + VALUE);
        fields.put("rest.Credential", VALUE);
        assertThat(new Settings("a", fields, null)).hasToString("Settings[id=a, fields={credential=***, rest.Credential=***}, further=null]");
        assertThat(SecretComponents.isSecretName("credential")).isFalse();
        for (String more : List.of("passwords", "apiKeys", "password1", "clientSecret2")) {
            assertThat(SecretComponents.isSecretName(more)).as(more).isTrue();
        }
    }

    /** What holds itself is printed the way the JDK prints it, and not without end. */
    @Test
    void aMapOrAListThatHoldsItselfIsPrintedOnce() {
        java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("password", VALUE);
        map.put("self", map);
        List<Object> list = new java.util.ArrayList<>(List.of(1));
        list.add(list);
        assertThat(new Settings("a", map, list)).hasToString("Settings[id=a, fields={password=***, self=(this Map)}, further=[1, (this Collection)]]");
    }

    @Test
    void theOneTimeCodeOfAnInvitationIsASecretByItsName() {
        assertThat(new Invitation("etl@example.test", VALUE)).hasToString("Invitation[email=etl@example.test, invite=***]");
    }

    @Test
    void theSingleUseResponseCodeOfAWalletIsASecretByItsName() {
        assertThat(new WalletAnswer("request-1", VALUE)).hasToString("WalletAnswer[requestId=request-1, responseCode=***]");
    }

    /** The passwords a connection address carries, in each of the forms the drivers take them. */
    @Test
    void anAddressLosesItsPasswords_andKeepsEverythingElse() {
        java.util.Map<String, String> expected = new java.util.LinkedHashMap<>();
        expected.put("jdbc:postgresql://etl:" + VALUE + "@db:5432/w?sslmode=require", "jdbc:postgresql://etl:***@db:5432/w?sslmode=require");
        expected.put("r2dbc:postgresql://etl:p@" + VALUE + "@db/w", "r2dbc:postgresql://etl:***@db/w");
        expected.put("redis://:" + VALUE + "@cache:6379", "redis://:***@cache:6379");
        expected.put("jdbc:postgresql://db/w?user=etl&password=" + VALUE + "&ssl=true", "jdbc:postgresql://db/w?user=etl&password=***&ssl=true");
        expected.put("jdbc:mysql://db/w?useSSL=true&trustCertificateKeyStorePassword=" + VALUE,
                "jdbc:mysql://db/w?useSSL=true&trustCertificateKeyStorePassword=***");
        expected.put("jdbc:sqlserver://db:1433;databaseName=w;Password={a;" + VALUE + "};encrypt=true",
                "jdbc:sqlserver://db:1433;databaseName=w;Password=***;encrypt=true");
        expected.forEach((url, masked) -> assertThat(SecretComponents.address(url)).isEqualTo(masked).doesNotContain(VALUE));

        for (String clean : List.of("jdbc:postgresql://db:5432/w", "jdbc:postgresql://a:5432,b:5432/w?user=etl@example.test",
                "jdbc:postgresql://[::1]:5432/w?user=etl@example.test", "https://kc.example.test/token", "")) {
            assertThat(SecretComponents.address(clean)).isEqualTo(clean);
        }
        assertThat(SecretComponents.address(null)).isNull();
    }

    /** A key is judged by the secret word in it, wherever that stands; only the name of a public key is none. */
    @Test
    void aMapsKeyIsASecretWhenItHoldsASecretWord_whereverTheWordStands() {
        for (String key : List.of("adls.sas-token.acct.dfs.core.windows.net", "adls.auth.shared-key.account.key", "storage.shared_key", "header.Authorization",
                "credentials", "credential-type", "publicKeyCredential", "catalog.public.client-secret", "passwords", "password1", "client-secret",
                "sasUrl", "account.sas", "fs.azure.account.key.acct", "X-Amz-Signature", "sig", "db.pass", "s3.access-key-id", "Set-Cookie")) {
            assertThat(new Settings("a", java.util.Map.of(key, VALUE), null).toString()).as(key).contains(key + "=***").doesNotContain(VALUE);
        }
        for (String key : List.of("public-key", "signer.public_jwk", "publicKeyJwk", "region", "sasl.mechanism", "design", "passive", "publicId")) {
            assertThat(new Settings("a", java.util.Map.of(key, "shown"), null).toString()).as(key).contains(key + "=shown");
        }
        assertThat(new Settings("a", java.util.Map.of("https://etl:" + VALUE + "@h", "shown"), null).toString()).as("a key that is an address")
                .contains("https://etl:***@h=shown").doesNotContain(VALUE);
    }

    /** One strict form is read and loses its secrets; of every other address only where it leads is shown, or nothing. */
    @Test
    void anAddressOutsideTheStrictFormShowsItsOriginOrNothing() {
        String withheld = "<address withheld>";
        java.util.Map<String, String> expected = new java.util.LinkedHashMap<>();
        expected.put("jdbc:mysql://h/db?user=a&password1=" + VALUE, "jdbc:mysql://h/db?user=a&password1=***");
        expected.put("jdbc:mysql://h/db?pass%77ord=" + VALUE, "jdbc:mysql://h/db?pass%77ord=***");
        expected.put("jdbc:mysql://h/db?pass%2577ord=" + VALUE, "jdbc:mysql://h/db?pass%2577ord=***");
        expected.put("jdbc:mysql://h/db?p%61ssword=" + VALUE, "jdbc:mysql://h/db?p%61ssword=***");
        expected.put("jdbc:mysql://h/db?pass%zzord=" + VALUE, "jdbc:mysql://h/db?pass%zzord=***");
        expected.put("https://h/db?sv=1&sig=" + VALUE, "https://h/db?sv=1&sig=***");
        expected.put("https://h/a?next=https%3A%2F%2Fu%3A" + VALUE + "%40h", "https://h/a?next=***");
        expected.put("https://h/a?url=b%3Fpassword%3D" + VALUE, "https://h/a?url=***");
        expected.put("https://" + VALUE + "@h/db", "https://***@h/db");
        expected.put("jdbc:mysql://(host=h,port=3306,user=a,password=" + VALUE + ")/db", withheld);
        expected.put("jdbc:mysql://address=(host=h)(user=a)(password=" + VALUE + ")/db", withheld);
        expected.put("jdbc:oracle:thin:scott/" + VALUE + "@h:1521/x", withheld);
        expected.put("jdbc:oracle:oci8:scott/" + VALUE, withheld);
        expected.put("scott/" + VALUE + "@h:1521/x", withheld);
        expected.put("jdbc:mysql://u:my " + VALUE + "@h/db", withheld);
        expected.put("https://u:1234/" + VALUE + "@h/db", withheld);
        expected.put("https://u:1234?a=" + VALUE + "@h/db", withheld);
        expected.put("r2dbc:mysql://etl:a/" + VALUE + "@db/w", withheld);
        expected.put("https://u%3A" + VALUE + "@h/db", withheld);
        expected.put("https://a:b@h1/ then https://c:x/" + VALUE + "@h2/", withheld);
        expected.put("see https://h/a?password=" + VALUE, withheld);
        expected.put("Server=h;Password=my " + VALUE, withheld);
        expected.put("LoginModule required password=\"" + VALUE + "\";", withheld);
        expected.put("jdbc:sqlserver://h:1433;user=a;password=my " + VALUE + ";x=1", "jdbc:sqlserver://h:1433");
        expected.put("jdbc:sqlserver://h;password={a}}" + VALUE + "};x=1", "jdbc:sqlserver://h");
        expected.put("https://h:8443/a#access_token=" + VALUE, "https://h:8443");
        expected.put("https://h/a?" + VALUE, "https://h");
        expected.put("https://h/a&password=" + VALUE, "https://h");
        expected.put("https://h/a?b=c?password=" + VALUE, "https://h");
        expected.put("https://h/a?b=\u0000;password=" + VALUE, "https://h");
        expected.forEach((url, shown) -> {
            assertThat(SecretComponents.address(url)).as(url).isEqualTo(shown).doesNotContain(VALUE);
            assertThat(new Settings("a", url, List.of(url)).toString()).as(url).isEqualTo("Settings[id=a, fields=" + shown + ", further=[" + shown + "]]");
        });
        for (String clean : List.of("jdbc:sqlserver://h\\inst:1433;databaseName=w;encrypt=true", "jdbc:h2:mem:w;DB_CLOSE_DELAY=-1", "file:///etc/iron/a.yml",
                "s3://lake/warehouse", "https://h/a?public_key=MFk", "etl@example.test", "a plain text: with a colon", "db:5432", "a=b;c=d")) {
            assertThat(SecretComponents.address(clean)).isEqualTo(clean);
        }
    }

    /** Above 4 KB an address is not read at all, and no text costs more than its length. */
    @Test
    void aLongAddressIsWithheldUnread_andALongTextIsReadOnce() {
        String path = "a".repeat(4096 - "https://h/".length());
        assertThat(SecretComponents.address("https://h/" + path)).endsWith(path);
        assertThat(SecretComponents.address("https://h/" + path + "a")).isEqualTo("<address withheld>");
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () -> {
            for (String part : List.of("//a:x", "?a={", ";a=", "a@", "a:", "a", ",a", "%41", "jdbc:")) {
                for (int length : new int[] {4000, 2_000_000}) {
                    String text = part.repeat(length / part.length());
                    SecretComponents.address(text);
                    SecretComponents.address("https://h/?" + text);
                    SecretComponents.address("https://" + text);
                }
            }
        });
    }

    /** A webhook's key stands in its path or its query, so of such an address only scheme, host and port are ever shown. */
    @Test
    void ofAnAddressThatIsASecretOnlySchemeHostAndPortStay() {
        java.util.Map<String, String> expected = new java.util.LinkedHashMap<>();
        expected.put("https://hooks.example.test/services/" + VALUE, "https://hooks.example.test");
        expected.put(" https://etl:" + VALUE + "@hooks.example.test:8443/a?key=" + VALUE + "#" + VALUE + " ", "https://hooks.example.test:8443");
        expected.put("http://" + VALUE + "@[2001:db8::1]:80/", "http://[2001:db8::1]:80");
        expected.forEach((url, origin) -> assertThat(SecretComponents.origin(url)).isEqualTo(origin).doesNotContain(VALUE));

        for (String none : new String[] {null, "", "hooks.example.test/" + VALUE, "https:///" + VALUE, "https://h.example.test/a b" + VALUE, "mailto:" + VALUE}) {
            assertThat(SecretComponents.origin(none)).isEqualTo("<an address that cannot be read>");
            assertThat(SecretComponents.origin(none, "no address")).isEqualTo("no address");
        }
    }

    @Test
    void anAddressThatCannotBeReadIsRefusedByWhatIsWrong_neverQuoted_noCauseThatQuotesIt() {
        assertThat(SecretComponents.uri("the target", "https://h.example.test/a?b=c")).isEqualTo(java.net.URI.create("https://h.example.test/a?b=c"));

        assertThatThrownBy(() -> SecretComponents.uri("the target", "https://h.example.test/" + VALUE + " x"))
                .isInstanceOf(IllegalArgumentException.class).hasNoCause()
                .hasMessage("the target is malformed: Illegal character in path at character " + (24 + VALUE.length()));
    }

    @Test
    void aRecordsTextLosesThePasswordOfTheAddressInIt() {
        assertThat(new JdbcEndpoint("jdbc:postgresql://db/w?password=" + VALUE, "etl", null).toString())
                .contains("jdbc:postgresql://db/w?password=***").doesNotContain(VALUE);
    }

    @Test
    void theDatasourceRecordsKeepTheirUrlAndLoseTheirSecrets() {
        var iceberg = new IcebergTargetConfig("rest", "https://polaris.example.test/api/catalog", "lake", "lake", null, VALUE, VALUE,
                null, null, null, null, null, null, null, null, VALUE, null, null, null, null, null);
        for (Record carrier : List.of(
                new JdbcEndpoint("jdbc:postgresql://db/w", "etl", VALUE),
                new DatasourceRegistryEntry("ICEBERG", "jdbc:postgresql://db/w", "etl", VALUE, null, null, iceberg, null, null),
                iceberg)) {
            assertThat(carrier.toString()).doesNotContain(VALUE).contains("***");
        }
        assertThat(new JdbcEndpoint("jdbc:postgresql://db/w", "etl", VALUE).toString()).contains("jdbc:postgresql://db/w", "etl");
    }
}
