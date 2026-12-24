// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import java.lang.reflect.RecordComponent;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A record's generated {@code toString} prints every component, so a password, token or key it carries
 * reaches the first log line or error message that names the record. A record that carries one overrides {@code toString}
 * with {@link #redacted}; a test of Iron-Flow's build refuses one that does not.
 */
public final class SecretComponents {

    private static final String REDACTED = "***";

    private static final Pattern SECRET_NAME = Pattern.compile(
            "(?i).*(password|passwd|pwd|passphrase|secret|token|accesskey|secretkey|privatekey|signingkey|signerkey|apikey|jwk|invite|responsecode)s?\\d*");

    /** The words that make a map's key or an address's parameter a secret wherever they stand in it; written without what separates words. */
    private static final Pattern SECRET_IN_KEY = Pattern.compile("password|passwd|pwd|passphrase|passcode|secret|token|accesskey|privatekey|signingkey"
            + "|signerkey|apikey|sharedkey|accountkey|encryptionkey|masterkey|jwk|credential|authorization|signature|bearer|cookie|invite|responsecode");

    /** The same for words too short to look for inside another one: {@code sas} is a secret, {@code sasl} is none. */
    private static final Pattern SHORT_SECRET_WORD = Pattern.compile("(?<![A-Za-z])(?i:sas|sig|pass|pw)(?![a-z])|(?<=[a-z0-9])(?:Sas|Sig|Pass|Pw)(?![a-z])");

    /** A public key is no secret. */
    private static final Pattern PUBLIC_KEY = Pattern.compile(".*public(?:key|jwk|keyjwk)s?");

    /** What a name writes between its words: {@code secret-key}, {@code secret_key} and {@code secretKey} are one name. */
    private static final Pattern BETWEEN_WORDS = Pattern.compile("[-_.\\s]");

    /** What stands for an address of which nothing may be shown. */
    private static final String WITHHELD = "<address withheld>";

    /** A longer address is not read. */
    private static final int MAX_ADDRESS = 4096;

    private static final String SCHEME = "[A-Za-z][A-Za-z0-9+.-]*(?::[A-Za-z0-9+.-]+){0,4}";
    private static final String HOST = "(?:[A-Za-z0-9._-]+|\\[[0-9A-Fa-f:.]+(?:%[A-Za-z0-9._-]+)?])(?:\\\\[A-Za-z0-9_$-]+)?(?::\\d{1,5})?";
    private static final String HOSTS = HOST + "(?:," + HOST + "){0,63}";

    /** The strict form up to its parameters: scheme, user, password, hosts, path. The password goes up to the authority's last {@code @}. */
    private static final Pattern HEAD = Pattern.compile("((?:" + SCHEME + ":)?//)(?:([^:/?#;@\\s\\p{Cc}\\u2028\\u2029,()=&]*)(:[^/?#;\\s\\p{Cc}\\u2028\\u2029]*)?@)?((?:"
            + HOSTS + ")?)((?:/[^?#;@&=\\s\\p{Cc}\\u2028\\u2029]*)?)");

    /** The strict form of a database in the program itself, which has no login in its address. */
    private static final Pattern EMBEDDED = Pattern.compile("(?i)jdbc:(?:h2|hsqldb|sqlite|duckdb|derby):[^?#;@&=\\s\\p{Cc}\\u2028\\u2029]*");

    /** One {@code name=value}; SQL Server writes a value with a {@code ;} in it in braces. */
    private static final Pattern PARAMETER = Pattern.compile("([^=?&;#@{}\\s\\p{Cc}\\u2028\\u2029]+)=(\\{[^{}\\p{Cc}\\u2028\\u2029]*}|[^?&;#{}\\s\\p{Cc}\\u2028\\u2029]*)");

    /** Where an address leads that is not of the strict form. */
    private static final Pattern ORIGIN = Pattern.compile("(" + SCHEME + "://" + HOSTS + ")(?=[/?#;]|$)");

    /** The only value an {@code @} may stand in: a user's name that is an email address. */
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9.-]{1,255}");
    private static final Pattern USER_NAME = Pattern.compile("(?i)user|username|uid|email");

    private SecretComponents() { }

    /**
     * Whether a record's component of this name holds a secret: judged by how the name ends, whatever stands between its words, and a
     * public key is none. What a map's key or an address's parameter is called was chosen by somebody else, so those are judged more
     * strictly: any secret word in them counts.
     */
    public static boolean isSecretName(String name) {
        String words = BETWEEN_WORDS.matcher(name).replaceAll("");
        return SECRET_NAME.matcher(words).matches() && !words.toLowerCase(Locale.ROOT).contains("public");
    }

    /** Whether a map's key or a parameter names a secret: a secret word anywhere in it, or a name too long to be one. */
    private static boolean isSecretKey(String name) {
        if (name.length() > 512) {
            return true;
        }
        String words = BETWEEN_WORDS.matcher(name).replaceAll("").toLowerCase(Locale.ROOT);
        return !PUBLIC_KEY.matcher(words).matches() && (SECRET_IN_KEY.matcher(words).find() || SHORT_SECRET_WORD.matcher(name).find());
    }

    /**
     * {@code record} as its generated {@code toString} prints it, with {@code ***} for every component whose name says it
     * holds a secret ({@link #isSecretName}) and for each one in {@code alsoSecret}, and a text that is an address without its
     * secrets ({@link #address}). A map is read the same way: a key that holds a secret word anywhere ({@code password1}, {@code
     * header.Authorization}, {@code adls.sas-token.acct}) hides its value, unless it ends in the name of a public key. So is what a map, a
     * list, an {@code Optional} or a map's entry holds, at any depth. An absent (null) value stays visible.
     */
    public static String redacted(Record record, String... alsoSecret) {
        List<String> named = List.of(alsoSecret);
        StringJoiner out = new StringJoiner(", ", record.getClass().getSimpleName() + "[", "]");
        for (RecordComponent component : record.getClass().getRecordComponents()) {
            String name = component.getName();
            Object value = value(record, component);
            out.add(name + "=" + (value != null && (named.contains(name) || isSecretName(name)) ? REDACTED : shown(value)));
        }
        return out.toString();
    }

    /** {@code value} as its own {@code toString} prints it, without the secrets a map, an entry or an address in it names. */
    private static String shown(Object value) {
        return switch (value) {
            case null -> "null";
            case String text -> address(text);
            case Map<?, ?> map -> {
                StringJoiner out = new StringJoiner(", ", "{", "}");
                map.forEach((key, held) -> out.add(held == map ? key + "=(this Map)" : entry(key, held)));
                yield out.toString();
            }
            case Map.Entry<?, ?> entry -> entry(entry.getKey(), entry.getValue());
            case Optional<?> held when held.isPresent() -> "Optional[" + shown(held.get()) + "]";
            case Collection<?> held -> {
                StringJoiner out = new StringJoiner(", ", "[", "]");
                held.forEach(each -> out.add(each == held ? "(this Collection)" : shown(each)));
                yield out.toString();
            }
            default -> value.toString();
        };
    }

    private static String entry(Object key, Object held) {
        String name = String.valueOf(key);
        return address(name) + "=" + (held != null && isSecretKey(name) ? REDACTED : shown(held));
    }

    /**
     * {@code url} without the secrets it may carry, for a log line or a message that names a connection. Only one strict form is read:
     * {@code scheme://[user[:password]@]host[:port][,...][/path]}, then {@code name=value} parameters after {@code ?}, {@code &} or {@code ;}.
     * Of it the password goes, a web address's lone user (it may be a token), and the value of every parameter with a secret word in its
     * name or an address of its own in its value; the rest stays. Of any other address only {@code scheme://host[:port]} is shown, and
     * {@code <address withheld>} where that could be part of a login, where the address is longer than 4 KB, and for a text that gives a
     * secret by name ({@code Password=...}). A text that is no address stays as it is, and null stays null.
     */
    public static String address(String url) {
        if (url == null) {
            return null;
        }
        if (!isAddress(url)) {
            return namesASecret(url) ? WITHHELD : url;
        }
        if (url.length() > MAX_ADDRESS) {
            return WITHHELD;
        }
        String read = strict(url);
        if (read != null) {
            return read;
        }
        Matcher origin = ORIGIN.matcher(url.strip());
        return url.indexOf('@') < 0 && origin.lookingAt() ? origin.group(1) : WITHHELD;
    }

    /** Whether {@code text} has to be read as an address: it holds {@code //}, begins as a driver's url, or a login may stand before its {@code @}. */
    private static boolean isAddress(String text) {
        String begin = text.stripLeading();
        if (text.contains("//") || begin.regionMatches(true, 0, "jdbc:", 0, 5) || begin.regionMatches(true, 0, "r2dbc:", 0, 6)) {
            return true;
        }
        String beforeAt = text.substring(0, Math.max(text.lastIndexOf('@'), 0));
        return beforeAt.indexOf(':') >= 0 || beforeAt.indexOf('/') >= 0;
    }

    /** {@code url} in the strict form and without its secrets, or null when it is not of that form. */
    private static String strict(String url) {
        Matcher head = HEAD.matcher(url);
        Matcher embedded = EMBEDDED.matcher(url);
        StringBuilder out = new StringBuilder();
        int end;
        if (head.lookingAt()) {
            String user = head.group(2);
            if (user != null) {
                String plain = decoded(user);
                if (plain == null || plain.indexOf(':') >= 0 || plain.indexOf('/') >= 0) {
                    return null;
                }
                boolean web = head.group(3) == null && url.regionMatches(true, 0, "http", 0, 4);
                user = (web ? REDACTED : user) + (head.group(3) == null ? "" : ":" + REDACTED) + "@";
            }
            out.append(head.group(1)).append(user == null ? "" : user).append(head.group(4)).append(head.group(5));
            end = head.end();
        } else if (embedded.lookingAt()) {
            out.append(embedded.group());
            end = embedded.end();
        } else {
            return null;
        }
        Matcher parameter = PARAMETER.matcher(url);
        boolean asked = false;
        while (end < url.length()) {
            char separator = url.charAt(end);
            if (separator != ';' && separator != (asked ? '&' : '?')) {
                return null;
            }
            asked |= separator == '?';
            out.append(separator);
            end++;
            if (separator == ';' && end == url.length()) {
                break;
            }
            if (!parameter.region(end, url.length()).lookingAt()) {
                return null;
            }
            String name = parameter.group(1);
            String value = parameter.group(2);
            if (!value.startsWith("{") && value.indexOf('@') >= 0 && !(USER_NAME.matcher(name).matches() && EMAIL.matcher(value).matches())) {
                return null;
            }
            boolean secret = name.indexOf('%') >= 0 || isSecretKey(name) || carriesAddress(value);   // a driver decodes the name: an encoded one is not trusted
            out.append(name).append('=').append(!value.isEmpty() && secret ? REDACTED : value);
            end = parameter.end();
        }
        return out.toString();
    }

    /** Whether the value holds an address or a named secret of its own, encoded or in braces. */
    private static boolean carriesAddress(String value) {
        String plain = decoded(value);
        return plain == null || !EMAIL.matcher(plain).matches() && (isAddress(plain) || plain.indexOf('@') >= 0 || namesASecret(plain));
    }

    private static String decoded(String encoded) {
        try {
            return encoded.indexOf('%') < 0 ? encoded : URLDecoder.decode(encoded.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    /** Whether {@code text} gives a secret by name: {@code Password=...}, also with blanks or quotes around the name. */
    private static boolean namesASecret(String text) {
        for (int equals = text.indexOf('='); equals >= 0; equals = text.indexOf('=', equals + 1)) {
            int end = equals;
            while (end > 0 && " \t\"'".indexOf(text.charAt(end - 1)) >= 0) {
                end--;
            }
            int start = end;
            while (start > 0 && end - start <= 512 && " \t\r\n\"'?&;,(){}[]<>=!:".indexOf(text.charAt(start - 1)) < 0) {
                start--;
            }
            if (start < end && isSecretKey(text.substring(start, end))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Where {@code url} leads: {@code scheme://host[:port]}, and nothing else of it. For an address that may be a secret as a whole: a chat or
     * automation service's webhook holds its key in the path or the query, where {@link #address} leaves it. A text that is no such address is
     * said to be none, and not quoted.
     */
    public static String origin(String url) {
        return origin(url, "<an address that cannot be read>");
    }

    /** The same, and {@code unreadable} for a text that names no scheme and host. */
    public static String origin(String url, String unreadable) {
        try {
            URI uri = url == null ? null : URI.create(url.strip());
            if (uri != null && uri.getScheme() != null && uri.getHost() != null) {
                return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
            }
        } catch (IllegalArgumentException malformed) {
            // answered below: its message quotes the whole text
        }
        return unreadable;
    }

    /**
     * {@code url}, read. One that cannot be is refused by what is wrong in it and where, never quoted and without a cause: the messages of
     * {@link URI} hold the whole text. {@code what} names it for whoever reads the refusal.
     *
     * @throws IllegalArgumentException for a text that is no URI
     */
    public static URI uri(String what, String url) {
        try {
            return new URI(url);
        } catch (URISyntaxException malformed) {
            throw new IllegalArgumentException(what + " is malformed: " + malformed.getReason()
                    + (malformed.getIndex() < 0 ? "" : " at character " + (malformed.getIndex() + 1)));
        }
    }

    private static Object value(Record record, RecordComponent component) {
        try {
            component.getAccessor().setAccessible(true);   // a private nested record's accessor
            return component.getAccessor().invoke(record);
        } catch (ReflectiveOperationException | RuntimeException unreadable) {
            return "<unreadable: " + unreadable.getClass().getSimpleName() + ">";
        }
    }
}
