package dev.nitrogenium.lang;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Both languages have the same keys, the same placeholders and no empty strings. */
class LangSyncTest {
	private static final Pattern PLACEHOLDER = Pattern.compile("%(?:\\d+\\$)?[sd%]");

	private static JsonObject load(String name) throws Exception {
		try (InputStream in = LangSyncTest.class.getResourceAsStream("/assets/nitrogenium/lang/" + name)) {
			assertNotNull(in, name);
			return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}

	private static List<String> placeholders(String s) {
		List<String> out = new ArrayList<>();
		Matcher m = PLACEHOLDER.matcher(s);
		while (m.find()) out.add(m.group());
		out.sort(null);
		return out;
	}

	@Test
	void sameKeysAndPlaceholders() throws Exception {
		JsonObject en = load("en_us.json");
		JsonObject ru = load("ru_ru.json");
		assertEquals(en.keySet(), ru.keySet());
		for (String key : en.keySet()) {
			String e = en.get(key).getAsString();
			String r = ru.get(key).getAsString();
			assertEquals(placeholders(e), placeholders(r), key);
			assertTrue(!e.isEmpty() && !r.isEmpty(), key + " is empty");
		}
	}
}
