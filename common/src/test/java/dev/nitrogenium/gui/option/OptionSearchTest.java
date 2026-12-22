package dev.nitrogenium.gui.option;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OptionSearchTest {
	private static int match(String q, String name, String desc) {
		return OptionSearch.match(OptionSearch.words(OptionSearch.normalize(q)),
				OptionSearch.normalize(name), OptionSearch.normalize(desc));
	}

	@Test
	void wordsInAnyOrderAndCase() {
		assertEquals(OptionSearch.NAME, match("солн тени", "Тени от солнца", ""));
		assertEquals(OptionSearch.NAME, match("SUN shad", "Sun shadows", ""));
		assertEquals(OptionSearch.NONE, match("луна", "Тени от солнца", "Солнце"));
	}

	@Test
	void yoEqualsYe() {
		assertEquals(OptionSearch.NAME, match("ёлка", "Елка", ""));
		assertEquals(OptionSearch.NAME, match("тёпл", "Тёплый свет блоков", ""));
		assertEquals(OptionSearch.NAME, match("тепл", "Тёплый свет блоков", ""));
	}

	@Test
	void descriptionMatchesRankLower() {
		assertEquals(OptionSearch.DESCRIPTION, match("чанк фон", "Перестраивать чанки", "Всё делается в фоне"));
	}

	@Test
	void blankQueryMatchesNothing() {
		assertEquals(0, OptionSearch.words(OptionSearch.normalize("   ")).length);
		assertEquals(OptionSearch.NONE, match("  ", "Что угодно", ""));
	}
}
