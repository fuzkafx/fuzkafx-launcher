package com.fuzkafx.launcher;

import org.junit.Assert;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/** What people type for the apps they have, and what they expect at the top. */
public class NamesTest {
    private static final List<String> APPS = Arrays.asList(
            "Телефон", "Сообщения", "Камера", "Галерея", "Настройки", "Часы", "Календарь", "Калькулятор", "Контакты",
            "Telegram", "WhatsApp", "YouTube", "YouTube Music", "Instagram", "TikTok", "ВКонтакте", "Discord", "Facebook",
            "Google Chrome", "Gmail", "Google", "Карты", "Google Диск", "Google Play Маркет", "Netflix", "Spotify", "Zoom",
            "Samsung Health", "Samsung Notes", "Samsung Wallet", "Galaxy Store", "Kaspi.kz", "Halyk", "Яндекс Go", "Яндекс Музыка",
            "Wildberries", "OZON", "AliExpress", "Авито", "2GIS", "GitHub", "Microsoft Excel", "Microsoft Word", "Steam",
            "Twitch", "Clash Royale", "Brawl Stars", "Roblox", "Xbox", "CapCut", "ChatGPT", "Claude", "Pinterest",
            "Reddit", "Viber", "Skype", "Shazam", "Messenger", "Threads", "X", "Booking.com", "Сбербанк Онлайн", "Agar.io",
            "Lightroom", "Tools", "Minecraft", "Pokémon GO", "Bixby");

    private static List<String> find(String q) {
        return Names.find(APPS, q, s -> s, s -> 0);
    }

    private static void top(String q, String want) {
        List<String> got = find(q);
        Assert.assertFalse("«" + q + "»: nothing found instead of " + want, got.isEmpty());
        Assert.assertEquals("«" + q + "» " + got, want, got.get(0));
    }

    private static void has(String q, String want) {
        List<String> got = find(q);
        Assert.assertTrue("«" + q + "» has no " + want + ": " + got, got.contains(want));
    }

    @Test
    public void russianForEnglishNames() {
        String[][] t = {{"телеграм", "Telegram"}, {"телег", "Telegram"}, {"ютуб", "YouTube"}, {"ют", "YouTube"}, {"ютюб", "YouTube"},
                {"вк", "ВКонтакте"}, {"ватсап", "WhatsApp"}, {"вотсап", "WhatsApp"}, {"вацап", "WhatsApp"},
                {"инстаграм", "Instagram"}, {"инста", "Instagram"}, {"тикток", "TikTok"}, {"тик ток", "TikTok"},
                {"дискорд", "Discord"}, {"фейсбук", "Facebook"}, {"хром", "Google Chrome"}, {"гугл", "Google"},
                {"гугл хром", "Google Chrome"}, {"нетфликс", "Netflix"}, {"спотифай", "Spotify"}, {"зум", "Zoom"}, {"каспи", "Kaspi.kz"},
                {"халык", "Halyk"}, {"вайлдберриз", "Wildberries"}, {"алиэкспресс", "AliExpress"}, {"али", "AliExpress"},
                {"гитхаб", "GitHub"}, {"эксель", "Microsoft Excel"}, {"ворд", "Microsoft Word"}, {"стим", "Steam"},
                {"твич", "Twitch"}, {"клеш рояль", "Clash Royale"}, {"бравл старс", "Brawl Stars"}, {"роблокс", "Roblox"},
                {"иксбокс", "Xbox"}, {"капкут", "CapCut"}, {"чатгпт", "ChatGPT"}, {"чат гпт", "ChatGPT"}, {"клод", "Claude"},
                {"пинтерест", "Pinterest"}, {"реддит", "Reddit"}, {"вайбер", "Viber"}, {"скайп", "Skype"}, {"шазам", "Shazam"},
                {"мессенджер", "Messenger"}, {"тредс", "Threads"}, {"букинг", "Booking.com"}, {"лайтрум", "Lightroom"},
                {"майнкрафт", "Minecraft"}, {"джимейл", "Gmail"}, {"гмейл", "Gmail"}, {"покемон", "Pokémon GO"}, {"озон", "OZON"},
                {"биксби", "Bixby"}, {"самсунг", "Samsung Health"}, {"плей маркет", "Google Play Маркет"}};
        for (String[] p : t) top(p[0], p[1]);
    }

    @Test
    public void englishForRussianNames() {
        top("avito", "Авито");
        top("yandex", "Яндекс Go");
        top("vk", "ВКонтакте");
        top("calculator", "Калькулятор");
        top("camera", "Камера");
        top("sber", "Сбербанк Онлайн");
    }

    @Test
    public void wrongLayout() {
        top("ntktuhfv", "Telegram");
        top("dfncfg", "WhatsApp");
        top("нщгегиу", "YouTube");
        top("еудупкфь", "Telegram");
        top("rfvthf", "Камера");
        top("yfcnhjqrb", "Настройки");
    }

    @Test
    public void wordsAndFirstLetters() {
        top("маркет", "Google Play Маркет");
        top("music", "YouTube Music");
        top("бс", "Brawl Stars");
        top("cr", "Clash Royale");
        top("кр", "Clash Royale");
        top("2гис", "2GIS");
        top("tube", "YouTube");
        top("pokemon", "Pokémon GO");
        has("т", "Telegram");
        has("т", "Телефон");
        top("тел", "Телефон");
        has("тел", "Telegram");
    }

    @Test
    public void slipsOfTheFinger() {
        top("telgram", "Telegram");
        top("инстаграмм", "Instagram");
        top("настроики", "Настройки");
        top("калькулятр", "Калькулятор");
        top("spotfy", "Spotify");
    }

    @Test
    public void nothingForNonsense() {
        for (String q : new String[]{"игры", "зум", "самолет", "щщщщ", "xyzxyz", ".", "музыка"}) {
            List<String> got = find(q);
            Assert.assertFalse("«" + q + "» " + got, got.contains("Agar.io") || got.contains("Samsung Health") || got.size() > 3);
        }
        Assert.assertEquals("Яндекс Музыка", find("музыка").get(0));
        Assert.assertTrue(find("щщщщ").isEmpty());
        Assert.assertTrue(find("самолет").isEmpty());
    }

    /** Of two that fit equally well the one opened more often is first; a better fit still wins. */
    @Test
    public void usedMoreComesFirst() {
        List<String> got = Names.find(APPS, "samsung", s -> s, s -> s.equals("Samsung Wallet") ? 9 : 0);
        Assert.assertEquals("Samsung Wallet", got.get(0));
        got = Names.find(APPS, "те", s -> s, s -> s.equals("Telegram") ? 9 : 0);
        Assert.assertEquals("Telegram", got.get(0));
        got = Names.find(APPS, "play", s -> s, s -> 0);
        Assert.assertEquals("Google Play Маркет", got.get(0));
    }
}
