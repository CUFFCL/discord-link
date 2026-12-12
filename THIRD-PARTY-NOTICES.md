# Third-party notices

DiscordLink itself is licensed under the MIT License (see [LICENSE](LICENSE)). The plugin jar also contains the
libraries below, unmodified except that most are moved to the package `com.cuffcl.discordlink.libs` so they cannot
clash with other plugins. The full licence texts are in the jar under `META-INF/licenses/`, and the libraries' own
NOTICE files are merged into `META-INF/NOTICE`.

| Library | Version | Licence | Source |
| --- | --- | --- | --- |
| JDA | 5.6.1 | Apache-2.0 | <https://github.com/discord-jda/JDA> |
| nv-websocket-client | 2.14 | Apache-2.0 | <https://github.com/TakahikoKawasaki/nv-websocket-client> |
| OkHttp | 4.12.0 | Apache-2.0 | <https://github.com/square/okhttp> |
| Okio | 3.6.0 | Apache-2.0 | <https://github.com/square/okio> |
| Kotlin standard library | 1.8.21 (common 1.9.10) | Apache-2.0 | <https://github.com/JetBrains/kotlin> |
| Jackson (core, databind, annotations) | 2.18.3 | Apache-2.0; bundled FastDoubleParser and fast_float parts are MIT | <https://github.com/FasterXML/jackson> |
| Apache Commons Collections | 4.4 | Apache-2.0 | <https://commons.apache.org/proper/commons-collections/> |
| HikariCP | 6.3.3 | Apache-2.0 | <https://github.com/brettwooldridge/HikariCP> |
| Trove (`net.sf.trove4j:core`) | 3.1.0 | LGPL-2.1 | <https://bitbucket.org/trove4j/trove> |

Trove is included unchanged in its original package `gnu.trove`. Its source code is available from the address
above and from Maven Central:
<https://repo1.maven.org/maven2/net/sf/trove4j/core/3.1.0/core-3.1.0-sources.jar>

You may replace the `gnu/trove` classes in the jar with another compatible build of the library.

The database drivers (SQLite JDBC and MySQL Connector/J) and SLF4J are not included: Paper provides them.
