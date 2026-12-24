// SPDX-License-Identifier: Apache-2.0
// Copyright (c) Dapp-IT Solutions GmbH in der Gründung

package de.dappit.iron.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** The example of the library's README runs as it stands there. */
class ReadmeExampleTest {

    private static final String README = "iron.library.readme";

    @Test
    void theExampleOfTheReadmeRuns() throws Exception {
        // the README's example
        JdbcUrlAllowlist.require("jdbc:postgresql://db:5432/sales?sslmode=verify-full", "sales");

        String reason = "";
        try {
            JdbcUrlAllowlist.require("jdbc:postgresql://db:5432/sales?socketFactory=x.Y", "sales");
        } catch (JdbcUrlAllowlist.Refused refused) {
            reason = refused.getMessage();
        }
        // the README's example
        assertThat(reason).contains("socketFactory").doesNotContain("x.Y");
    }

    @Test
    @EnabledIfSystemProperty(named = README, matches = ".+", disabledReason = "only the library's own repository has this README, and its pom names it")
    void theReadmeShowsTheLinesBetweenTheTwoMarksWordForWord() throws IOException {
        String source = Files.readString(Path.of("src/test/java/de/dappit/iron/model/ReadmeExampleTest.java"));
        String example = source.split("// the README's example\n")[1].stripIndent().stripTrailing();
        Path readme = Path.of(System.getProperty(README));
        assertThat(Files.readString(readme)).contains("```java\n" + example + "\n```\n");
    }
}
