package com.infinite.config;

import com.infinite.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** messages.yml accessor. Placeholders are passed as key/value pairs and inserted as unparsed text. */
public final class Messages {
    private final Map<String, String> raw = new HashMap<>();
    private final Map<String, List<String>> lists = new HashMap<>();
    private final String prefix;

    public Messages(YamlConfiguration y) {
        for (String k : y.getKeys(true)) {
            if (y.isList(k)) lists.put(k, y.getStringList(k));
            else if (y.isString(k)) raw.put(k, y.getString(k));
        }
        prefix = raw.getOrDefault("prefix", "");
    }

    public String raw(String key) { return raw.getOrDefault(key, "<red>Missing message: " + key); }

    public List<String> list(String key) { return lists.getOrDefault(key, List.of()); }

    /** Message with prefix; args are placeholder name/value pairs. Values are inserted as parsed MiniMessage. */
    public Component get(String key, String... args) {
        return Text.mm(prefix + raw(key), resolvers(args));
    }

    public Component plain(String key, String... args) {
        return Text.mm(raw(key), resolvers(args));
    }

    public static TagResolver resolvers(String... args) {
        if (args.length % 2 != 0) throw new IllegalArgumentException("placeholder args must be pairs");
        TagResolver.Builder b = TagResolver.builder();
        for (int i = 0; i < args.length; i += 2) b.resolver(Placeholder.parsed(args[i], args[i + 1]));
        return b.build();
    }
}
