package org.example.maniacrevolution.gui.pages;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.example.maniacrevolution.character.CharacterClass;
import org.example.maniacrevolution.character.CharacterRegistry;
import org.example.maniacrevolution.character.CharacterType;
import org.example.maniacrevolution.character.TagRegistry;
import org.example.maniacrevolution.capability.AddictionCapability;
import org.example.maniacrevolution.gui.GuideScreen;
import org.example.maniacrevolution.gui.GuideTheme;
import org.example.maniacrevolution.item.SyringeItem;
import org.example.maniacrevolution.helsing.HelsingBoltItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class CharactersPage extends GuidePage {
    private CharacterType currentFilter = null; // null = все
    private String selectedTag = null;
    private int scrollOffset = 0;
    private CharacterClass hoveredCharacter = null;
    private CharacterClass selectedCharacter = null;
    private int detailScrollOffset = 0;

    // ── Доп. секции для конкретных персонажей ────────────────────────────────
    // Заполняются один раз при первом обращении
    private static final Map<String, List<ExtraSection>> EXTRA_SECTIONS = new HashMap<>();

    static {
        buildExtraSections();
    }

    // ── Размеры фрески ────────────────────────────────────────────────────────
    private static final int FRESCO_WIDTH = 200;
    private static final int FRESCO_HEIGHT = 500;
    private static final int FRESCO_TEXTURE_WIDTH = 640;
    private static final int FRESCO_TEXTURE_HEIGHT = 960;
    private static final float FRESCO_SCALE = 0.3f; // Масштаб для списка
    private static final int SCALED_FRESCO_WIDTH = (int) (FRESCO_WIDTH * FRESCO_SCALE);
    private static final int SCALED_FRESCO_HEIGHT = (int) (FRESCO_HEIGHT * FRESCO_SCALE);

    public CharactersPage(GuideScreen parent) {
        super(parent);
    }

    @Override
    public void init(int guiLeft, int guiTop, int guiWidth, int guiHeight) {
        super.init(guiLeft, guiTop, guiWidth, guiHeight);
        scrollOffset = 0;
        detailScrollOffset = 0;
        selectedCharacter = null;
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        renderBackButton(gui, mouseX, mouseY);

        if (selectedCharacter != null) {
            renderCharacterDetails(gui, mouseX, mouseY);
        } else {
            renderCharacterList(gui, mouseX, mouseY);
        }
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  ДОПОЛНИТЕЛЬНЫЕ СЕКЦИИ ДЛЯ ПЕРСОНАЖЕЙ
    // ═════════════════════════════════════════════════════════════════════════

    private static void buildExtraSections() {
        {
            List<ExtraSection> bolts = new ArrayList<>();
            for (var kind : HelsingBoltItem.Kind.values()) {
                bolts.add(new ExtraHeader(kind.key()) {
                    @Override String localized(String key) { return Component.translatable(key).getString(); }
                });
                bolts.add(new ExtraText("") {
                    @Override String localized(String fallback) { return HelsingBoltItem.description(kind).getString(); }
                });
                bolts.add(new ExtraSpacer(4));
            }
            registerExtraSections("helsing", bolts);
        }

        // ── agent ─────────────────────────────────────────────────────────────
        {
            List<ExtraSection> s = new ArrayList<>();
            s.add(new ExtraHeader("§e§l📱 Планшет агента"));
            s.add(new ExtraText(
                    "Агент использует планшет для просмотра заказов и взаимодействия с магазином."));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/agent47_tablet.png", 400, 220,
                    "Планшет — основной инструмент агента"));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/agent_hunt.png", 400, 220,
                    "Вкладка охоты: показывает текущую цель"));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/agent_shop.png", 400, 220,
                    "Открытое меню магазина"));
            s.add(new ExtraSpacer(6));
            s.add(new ExtraHeader("§e§l👁 Вид со стороны цели"));
            s.add(new ExtraText(
                    "Когда вы получаете метку цели, на вашем экране появляется следующий элемент:"));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/agent_effect.png", 400, 220,
                    "Так выглядит экран у цели при получении метки"));
            registerExtraSections("agent", s);
        }

        // ── freddy_bear ───────────────────────────────────────────────────────
        {
            List<ExtraSection> s = new ArrayList<>();
            s.add(new ExtraHeader("§e§l⚡ Генератор Фредди"));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/generator_fnaf.png", 300, 150,
                    "Индикатор заряда генератора — правый угол экрана"));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/generator.png", 400, 220,
                    "Как выглядит генератор Фредди в мире"));
            registerExtraSections("freddy_bear", s);
        }

        // ── plague_doctor ─────────────────────────────────────────────────────
        {
            List<ExtraSection> s = new ArrayList<>();
            s.add(new ExtraHeader("§e§l☣ Индикатор чумы"));
            s.add(new ExtraText(
                    "Как понять, что на вас была наложена чума и какой прогресс болезни? " +
                            "Посмотрите на своё здоровье: полоска будет заполняться §aзелёным цветом§r — " +
                            "это индикатор того, сколько ещё нужно до получения урона."));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/plague.png", 400, 180,
                    "Зелёный прогресс на полоске HP = накопленная чума"));
            registerExtraSections("plague_doctor", s);
        }

        // ── alchemist ─────────────────────────────────────────────────────────
        {
            List<ExtraSection> s = new ArrayList<>();
            s.add(new ExtraHeader("§e§l🧪 Подсветка зельеварок"));
            s.add(new ExtraText(
                    "Не знаете где находятся зельеварки? Не проблема — " +
                            "алхимику они подсвечиваются на протяжении всей игры."));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/alch.png", 400, 220,
                    "Подсветка зельеварок на карте"));
            registerExtraSections("alchemist", s);
        }

        // ── doctor ────────────────────────────────────────────────────────────
        {
            List<ExtraSection> s = new ArrayList<>();
            s.add(new ExtraHeader("§e§l🩺 Планшет доктора"));
            s.add(new ExtraText(
                    "Пульс при открытии планшета показывает состояние выживших: " +
                            "§cчем быстрее ритм сердца — тем меньше у игрока HP§r. " +
                            "Если HP ниже 50%, вы можете отследить игрока и прийти к нему на помощь."));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/medic_tablet.png", 400, 220,
                    "Планшет доктора с пульсом игроков"));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/medic_interface.png", 400, 220,
                    "Полный интерфейс доктора"));
            registerExtraSections("doctor", s);
        }

        // ── mefedronshchik ──────────────────────────────────────────────────────
        {
            List<ExtraSection> s = new ArrayList<>();
            s.add(new ExtraHeader("§e§l⚠ Система зависимости"));
            s.add(new ExtraText(
                    "§cОсторожно, вы зависимый! Следите за своим состоянием."));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/addiction.png", 400, 180,
                    "Шкала зависимости"));
            s.add(new ExtraSpacer(6));
            s.add(new ExtraHeader("§e§lСтадии ломки"));
            s.add(new ExtraText("§70 стадия§r — точка отсчёта, никакого эффекта."));
            s.add(new ExtraText("§71 стадия§r — небольшая слабость."));
            s.add(new ExtraText("§72 стадия§r — замедление."));
            s.add(new ExtraText("§73 стадия§r — потемнение в глазах."));
            s.add(new ExtraSpacer(8));
            s.add(new ExtraText(
                    "Ломку можно снимать и останавливать с помощью §bбонга§r и §bшприцов адреналина§r."));
            s.add(new ExtraText(
                    "§c§l⚠ Внимательно прочитайте действие шприца!"));
            s.add(new ExtraSpacer(8));
            // ── Описание шприца ──
            s.add(new ExtraHeader("§b§l⚡ Шприц адреналина"));
            s.add(new ExtraText("§b● §fСнижает текущую шкалу зависимости §aна %s%%§f.",
                    Math.round(AddictionCapability.SYRINGE_REDUCE_PCT * 100)));
            s.add(new ExtraText("§b● §fДаёт скорость §7(эффекты складываются)§f."));
            s.add(new ExtraSpacer(4));
            s.add(new ExtraText("§e⚠ Деградация эффекта:"));
            s.add(new ExtraText("  §71-й шприц:§f Скорость %s §7на §f%s сек§f.",
                    SyringeItem.BASE_AMPLIFIER + 1, SyringeItem.BASE_DURATION_SECS));
            s.add(new ExtraText("  §7Каждый следующий:§c -1 сек §7длительности, минимум %s сек.",
                    SyringeItem.MIN_DURATION_SECS));
            s.add(new ExtraText("  §7Каждые %s шприца:§c -1 уровень §7скорости.",
                    SyringeItem.AMPLIFIER_LOSS_INTERVAL));
            s.add(new ExtraSpacer(4));
            s.add(new ExtraDangerText("§4☠ Опасность:"));
            s.add(new ExtraDangerText("  §c%s шприца подряд §7(за %s сек.) = §4§lСМЕРТЬ",
                    SyringeItem.OVERDOSE_SYRINGES, AddictionCapability.SYRINGE_WINDOW_TICKS / 20));
            s.add(new ExtraDangerText("  §cСтадия %s + %s шприца §7= §c%s%% шанс смерти каждые %s сек.",
                    AddictionCapability.DANGER_STAGE,
                    AddictionCapability.DANGER_MIN_TOTAL_SYRINGES,
                    Math.round(AddictionCapability.STAGE3_DEATH_CHANCE * 100),
                    AddictionCapability.DEATH_CHECK_INTERVAL / 20));
            s.add(new ExtraSpacer(4));
            s.add(new ExtraText("§7Каждый шприц ускоряет ломку."));
            registerExtraSections("mefedronshchik", s);
        }

        {
            List<ExtraSection> s = new ArrayList<>();
            s.add(new ExtraHeader("§5§lХранитель кошмаров"));
            s.add(new ExtraText("§7Хранитель кошмаров - медленный маньяк контроля. Он не играет через быстрые атаки: его основная сила в давлении взглядом, рассудке выживших и кошмарных испытаниях."));
            s.add(new ExtraText("§7В форме Хранителя нельзя атаковать обычным ударом и нельзя бегать. Он ходит медленнее привычных персонажей, поэтому ему важно заранее выбирать позицию, держать линию взгляда и вынуждать выживших ошибаться."));

            s.add(new ExtraSpacer(6));
            s.add(new ExtraHeader("§d§lВзгляд и рассудок"));
            s.add(new ExtraText("§7Когда Хранитель держит выжившего во взгляде, у цели начинает падать ментальное здоровье. Это не обычные HP, а отдельная шкала рассудка, которая появляется только когда в матче есть Хранитель."));
            s.add(new ExtraText("§7Чем дольше выживший находится под давлением взгляда, тем ближе он к кошмарному испытанию. Выжившим нужно разрывать обзор, прятаться за препятствиями и не давать Хранителю держать стабильную линию."));
            s.add(new ExtraText("§7У Хранителя есть способность 'Концентрированный кошмар': она резко снимает часть рассудка у цели во взгляде и вызывает первородный страх у персонажа. Это инструмент добивания рассудка, а не обычная атака."));

            s.add(new ExtraSpacer(6));
            s.add(new ExtraHeader("§c§lКокон"));
            s.add(new ExtraText("§7Когда рассудок выжившего ломается, игрок попадает в кошмарное испытание, а в обычном мире появляется кокон. Кокон нельзя сдвинуть, а обычные удары по нему не решают проблему."));
            s.add(new ExtraText("§7Кокон имеет запас прочности. Над ним отображается красная полоска: чем меньше прочности осталось, тем больше красная часть заменяется бордовой."));
            s.add(new ExtraText("§7Если кокон разрушить вовремя, выживший возвращается из испытания. Если команда игнорирует кокон, игрок остаётся один на один с испытанием и рискует получить тяжёлые последствия."));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/nightmare/cocoon.png", 420, 220,
                    "Кокон"));

            s.add(new ExtraSpacer(6));
            s.add(new ExtraHeader("§b§lИгла пробуждения"));
            s.add(new ExtraText("§7Игла пробуждения - ключевой предмет против кокона. Она выдаётся ограниченно: примерно одна игла на трёх игроков, поэтому носители иглы должны играть аккуратно и не рисковать без причины."));
            s.add(new ExtraText("§7Чтобы нанести урон кокону, игрок с иглой запускает мини-игру. Нужно провести линию по ломаному маршруту. Если точность ниже требуемого порога, урон не засчитывается."));
            s.add(new ExtraText("§7Если рука соскочила, линия тоже уходит с маршрута, и это снижает точность. Не пытайтесь прожимать иглу в панике: промах тратит время команды и может стоить спасения."));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/nightmare/needle_minigame.png", 420, 220,
                    "Мини-игра иглы"));

            s.add(new ExtraSpacer(6));
            s.add(new ExtraHeader("§6§lИспытания"));
            s.add(new ExtraText("§7Испытание начинается, когда рассудок выжившего падает до критического состояния. Внутри испытания игрок должен выполнить цель за ограниченное время, пока команда снаружи пытается открыть кокон."));
            s.add(new ExtraText("§7Испытания разделяют команду: один игрок занят выживанием внутри кошмара, остальные должны решить, спасать его иглой или продолжать основные задачи карты."));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/nightmare/maze.png", 420, 220,
                    "Испытание 1"));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/nightmare/area.png", 420, 220,
                    "Испытание 2"));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/nightmare/race.png", 420, 220,
                    "Испытание 3"));
            s.add(new ExtraImageCaption(
                    "guide/mechanics/characters/nightmare/chudic.png", 420, 220,
                    "Сущности, которая появляется на дороге смерти"));
            registerExtraSections("keeper_of_nightmares", s);
        }
    }

    private static void registerExtraSections(String characterId, List<ExtraSection> sections) {
        int textIndex = 0;
        for (ExtraSection section : sections) {
            if (!(section instanceof ExtraSpacer)) {
                section.translationKey = "guide.maniacrev.character_extra." + characterId + "." + textIndex++;
            }
        }
        EXTRA_SECTIONS.put(characterId, sections);
    }

    // ── Рендер доп. секций ────────────────────────────────────────────────────

    /**
     * Рендерит дополнительные секции для персонажа и возвращает новый Y.
     */
    private int renderExtraSections(GuiGraphics gui, String characterId, int startY, int maxWidth) {
        List<ExtraSection> sections = EXTRA_SECTIONS.get(characterId);
        if (sections == null) return startY;

        int y = startY;
        for (ExtraSection sec : sections) {
            y = sec.render(gui, font, guiLeft + 15, y, maxWidth);
        }
        return y;
    }

    /**
     * Подсчёт высоты доп. секций для расчёта maxScroll.
     */
    private int extraSectionsHeight(String characterId, int maxWidth) {
        List<ExtraSection> sections = EXTRA_SECTIONS.get(characterId);
        if (sections == null) return 0;
        int h = 0;
        for (ExtraSection sec : sections) h += sec.height(font, maxWidth);
        return h;
    }

    // ── Вспомогательные классы секций ────────────────────────────────────────

    private abstract static class ExtraSection {
        String translationKey;
        Object[] translationArgs = new Object[0];

        String localized(String fallback) {
            return trOr(translationKey, fallback, translationArgs);
        }

        abstract int height(net.minecraft.client.gui.Font font, int maxWidth);
        /** Рендерит секцию и возвращает следующий Y. */
        abstract int render(GuiGraphics gui, net.minecraft.client.gui.Font font, int x, int y, int maxWidth);
    }

    private static class ExtraHeader extends ExtraSection {
        final String text;
        ExtraHeader(String text) { this.text = text; }

        @Override int height(net.minecraft.client.gui.Font f, int w) { return 18; }

        @Override
        int render(GuiGraphics gui, net.minecraft.client.gui.Font f, int x, int y, int w) {
            gui.fill(x, y + 13, x + w, y + 14, 0xFF444444);
            gui.drawString(f, localized(text), x, y, 0xFFFFFF, false);
            return y + 18;
        }
    }

    private static class ExtraText extends ExtraSection {
        final String text;
        ExtraText(String text) { this.text = text; }
        ExtraText(String text, Object... args) { this.text = text; this.translationArgs = args; }

        private List<String> lines(net.minecraft.client.gui.Font f, int w) {
            List<String> result = new ArrayList<>();
            String[] words = localized(text).split(" ");
            StringBuilder line = new StringBuilder();
            for (String word : words) {
                String test = line.length() > 0 ? line + " " + word : word;
                if (f.width(test) > w) {
                    if (line.length() > 0) { result.add(line.toString()); line = new StringBuilder(word); }
                    else result.add(word);
                } else line = new StringBuilder(test);
            }
            if (line.length() > 0) result.add(line.toString());
            return result;
        }

        @Override int height(net.minecraft.client.gui.Font f, int w) { return lines(f, w).size() * 11 + 2; }

        @Override
        int render(GuiGraphics gui, net.minecraft.client.gui.Font f, int x, int y, int w) {
            List<String> ls = lines(f, w);
            for (int i = 0; i < ls.size(); i++) gui.drawString(f, ls.get(i), x, y + i * 11, 0xFFFFFF, false);
            return y + ls.size() * 11 + 2;
        }
    }

    /** Красный текст для предупреждений об опасности. */
    private static class ExtraDangerText extends ExtraSection {
        final String text;
        ExtraDangerText(String text) { this.text = text; }
        ExtraDangerText(String text, Object... args) { this.text = text; this.translationArgs = args; }

        private List<String> lines(net.minecraft.client.gui.Font f, int w) {
            List<String> result = new ArrayList<>();
            String[] words = localized(text).split(" ");
            StringBuilder line = new StringBuilder();
            for (String word : words) {
                String test = line.length() > 0 ? line + " " + word : word;
                if (f.width(test) > w) {
                    if (line.length() > 0) { result.add(line.toString()); line = new StringBuilder(word); }
                    else result.add(word);
                } else line = new StringBuilder(test);
            }
            if (line.length() > 0) result.add(line.toString());
            return result;
        }

        @Override int height(net.minecraft.client.gui.Font f, int w) { return lines(f, w).size() * 11 + 2; }

        @Override
        int render(GuiGraphics gui, net.minecraft.client.gui.Font f, int x, int y, int w) {
            // Фон-предупреждение
            int totalH = lines(f, w).size() * 11 + 2;
            gui.fill(x - 2, y - 1, x + w + 2, y + totalH, 0x55FF0000);
            List<String> ls = lines(f, w);
            for (int i = 0; i < ls.size(); i++) gui.drawString(f, ls.get(i), x, y + i * 11, 0xFF5555FF, false);
            return y + totalH;
        }
    }

    private static class ExtraImageCaption extends ExtraSection {
        final String path;
        final int imgW, imgH;
        final String caption;

        ExtraImageCaption(String path, int imgW, int imgH, String caption) {
            this.path = path; this.imgW = imgW; this.imgH = imgH; this.caption = caption;
        }

        @Override int height(net.minecraft.client.gui.Font f, int w) { return imgH + 6 + 13; }

        @Override
        int render(GuiGraphics gui, net.minecraft.client.gui.Font f, int x, int y, int maxWidth) {
            int w = Math.min(imgW, maxWidth);
            int h = imgW > maxWidth ? (int)(imgH * ((float) maxWidth / imgW)) : imgH;
            int imgX = x + (maxWidth - w) / 2;

            ResourceLocation tex = new ResourceLocation("maniacrev", "textures/gui/" + path);
            try {
                RenderSystem.setShaderTexture(0, tex);
                RenderSystem.enableBlend();
                gui.blit(tex, imgX, y, 0, 0, w, h, w, h);
                RenderSystem.disableBlend();
            } catch (Exception e) {
                gui.fill(imgX, y, imgX + w, y + h, 0xFF2a2a2a);
                gui.renderOutline(imgX, y, w, h, 0xFF555555);
                gui.drawString(f, "§8" + path, imgX + 4, y + h / 2 - 4, 0x888888, false);
            }
            // Подпись
            gui.drawCenteredString(f, "§8§o" + localized(caption), x + maxWidth / 2, y + h + 2, 0xAAAAAA);
            return y + h + 6 + 13;
        }
    }

    private static class ExtraSpacer extends ExtraSection {
        final int h;
        ExtraSpacer(int h) { this.h = h; }
        @Override int height(net.minecraft.client.gui.Font f, int w) { return h; }
        @Override int render(GuiGraphics gui, net.minecraft.client.gui.Font f, int x, int y, int w) { return y + h; }
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  END EXTRA SECTIONS
    // ═════════════════════════════════════════════════════════════════════════

    private void renderBackButton(GuiGraphics gui, int mouseX, int mouseY) {
        int btnX = guiLeft + 5;
        int btnY = guiTop + 10;
        int btnW = 80;
        int btnH = 18;

        GuideTheme.drawBackButton(gui, font, btnX, btnY, btnW,
                tr("guide.maniacrev.back_main"), GuideTheme.PURPLE, mouseX, mouseY);
    }

    private void renderCharacterList(GuiGraphics gui, int mouseX, int mouseY) {
        // Заголовок
        GuideTheme.drawPageTitle(gui, font, tr("guide.maniacrev.characters.title"),
                tr("guide.maniacrev.characters.subtitle"),
                guiLeft + guiWidth / 2, guiTop + 10, GuideTheme.PURPLE);

        // Фильтры по типу
        renderTypeFilters(gui, mouseX, mouseY);

        // Фильтр по тегам (если выбран тип)
        int tagFilterY = guiTop + 70;
        int listStartY = tagFilterY + 5;

        if (currentFilter != null) {
            renderTagFilter(gui, mouseX, mouseY, tagFilterY);
            listStartY = tagFilterY + 35;
        }

        // Список персонажей
        List<CharacterClass> characters = getFilteredCharacters();
        hoveredCharacter = null;

        int y = listStartY - scrollOffset;
        int entryHeight = SCALED_FRESCO_HEIGHT + 10;

        // ИСПРАВЛЕНО: Уменьшена видимая область снизу для индикатора прокрутки
        int bottomMargin = guiTop + guiHeight - 5; // Вместо -10

        gui.enableScissor(guiLeft + 10, listStartY, guiLeft + guiWidth, bottomMargin);

        for (CharacterClass character : characters) {
            if (y + entryHeight > listStartY && y < bottomMargin) {
                boolean hovered = isMouseOverCharacter(mouseX, mouseY, guiLeft + 10, y, guiWidth - 20, entryHeight, listStartY);

                if (hovered) {
                    hoveredCharacter = character;
                }

                renderCharacterEntry(gui, character, guiLeft + 10, y, hovered);
            }
            y += entryHeight;
        }

        gui.disableScissor();

        // ИСПРАВЛЕНО: Индикатор прокрутки размещён в зарезервированной области
//        if (characters.size() > 2) {
//            gui.drawString(font, "§8↑↓ Прокрутка", guiLeft + guiWidth - 85,
//                    guiTop + guiHeight - 30, 0xAAAAAA, false);
//        }
    }

    private void renderTypeFilters(GuiGraphics gui, int mouseX, int mouseY) {
        int btnY = guiTop + 45;
        int btnWidth = 85;
        int btnHeight = 18;
        int spacing = 5;
        int startX = guiLeft + (guiWidth - (btnWidth * 3 + spacing * 2)) / 2;

        renderFilterButton(gui, mouseX, mouseY, startX, btnY, btnWidth, btnHeight, tr("guide.maniacrev.characters.all"), null);
        renderFilterButton(gui, mouseX, mouseY, startX + btnWidth + spacing, btnY, btnWidth, btnHeight, tr("guide.maniacrev.characters.survivors"), CharacterType.SURVIVOR);
        renderFilterButton(gui, mouseX, mouseY, startX + (btnWidth + spacing) * 2, btnY, btnWidth, btnHeight, tr("guide.maniacrev.characters.maniacs"), CharacterType.MANIAC);
    }

    private void renderFilterButton(GuiGraphics gui, int mouseX, int mouseY, int x, int y, int width, int height, String text, CharacterType type) {
        boolean selected = (currentFilter == type);
        boolean hovered = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;

        int accent = type == CharacterType.SURVIVOR ? GuideTheme.BLUE
                : type == CharacterType.MANIAC ? GuideTheme.RED : GuideTheme.PURPLE;
        GuideTheme.drawButton(gui, font, x, y, width, height, text,
                accent, hovered, selected);
    }

    private void renderTagFilter(GuiGraphics gui, int mouseX, int mouseY, int y) {
        List<String> availableTags = getAvailableTags();

        if (availableTags.isEmpty()) return;

        int tagX = guiLeft + 10;
        int tagY = y;
        int maxTagY = y + 36; // ИСПРАВЛЕНО: Максимум 2 строки тегов

        String filterLabel = tr("guide.maniacrev.characters.filter");
        gui.drawString(font, filterLabel, tagX, tagY + 4, 0xAAAAAA, false);
        tagX += font.width(filterLabel) + 5;

        int displayedTags = 0;
        int maxTags = 12; // ИСПРАВЛЕНО: Максимум 12 тегов

        for (String tag : availableTags) {
            if (displayedTags >= maxTags) break; // ИСПРАВЛЕНО: Ограничение

            boolean selected = tag.equals(selectedTag);
            String tagName = TagRegistry.getTagDisplayName(tag);
            int tagWidth = font.width(tagName) + 8;

            boolean hovered = mouseX >= tagX && mouseX < tagX + tagWidth && mouseY >= tagY && mouseY < tagY + 16;

            GuideTheme.drawButton(gui, font, tagX, tagY, tagWidth, 16, tagName,
                    GuideTheme.PURPLE, hovered, selected);

            tagX += tagWidth + 3;
            displayedTags++;

            // Переносим на новую строку если не влезает
            if (tagX > guiLeft + guiWidth - 50) {
                tagX = guiLeft + 10;
                tagY += 18;

                // ИСПРАВЛЕНО: Проверяем, не вышли ли за пределы
                if (tagY >= maxTagY) break;
            }
        }
    }

    private void renderCharacterEntry(GuiGraphics gui, CharacterClass character, int x, int y, boolean hovered) {
        int width = guiWidth - 20;
        int height = SCALED_FRESCO_HEIGHT + 5;

        // Фон
        int accent = GuideTheme.PURPLE;
        GuideTheme.drawCard(gui, x, y, width, height, accent, hovered);

        // Фреска
        renderFresco(gui, character, x + 5, y + 3, FRESCO_SCALE);

        // Информация справа от фрески
        int infoX = x + SCALED_FRESCO_WIDTH + 15;
        int infoY = y + 10;

        // Имя
        String typeColor = character.getType() == CharacterType.SURVIVOR ? "§b" : "§c";
        gui.drawString(font, typeColor + "§l" + character.getName(), infoX, infoY, 0xFFFFFF, false);
        infoY += 12;

        // Тип
        String combatType = getCombatType(character);
        if (combatType != null) {
            gui.drawString(font, "§7" + combatType, infoX, infoY, 0xAAAAAA, false);
            infoY += 11;
        }

        // Сложность
        gui.drawString(font, tr("guide.maniacrev.characters.difficulty", character.getDifficultyStars()), infoX, infoY, 0xFFFFFF, false);
        infoY += 11;

        // Теги (первые 3)
        List<String> tags = character.getTags();
        if (!tags.isEmpty()) {
            String tagText = tags.stream().limit(3).map(TagRegistry::getTagDisplayName)
                    .collect(Collectors.joining("§7, §e"));
            gui.drawString(font, "§e" + tagText, infoX, infoY, 0xFFFFFF, false);
        }

        // Подсказка при наведении
        if (hovered) {
            gui.drawString(font, tr("guide.maniacrev.details") + "  →", infoX, y + height - 15, accent, false);
        }
    }

    private void renderFresco(GuiGraphics gui, CharacterClass character, int x, int y, float scale) {
        ResourceLocation texture = character.getFrescoTexture();

        try {
            gui.pose().pushPose();
            gui.pose().translate(x, y, 0);
            gui.pose().scale(scale, scale, 1.0f);

            RenderSystem.setShaderTexture(0, texture);
            RenderSystem.enableBlend();
            int imageHeight = Math.round(FRESCO_WIDTH * FRESCO_TEXTURE_HEIGHT / (float) FRESCO_TEXTURE_WIDTH);
            gui.blit(texture, 0, (FRESCO_HEIGHT - imageHeight) / 2, FRESCO_WIDTH, imageHeight,
                    0, 0, FRESCO_TEXTURE_WIDTH, FRESCO_TEXTURE_HEIGHT,
                    FRESCO_TEXTURE_WIDTH, FRESCO_TEXTURE_HEIGHT);
            RenderSystem.disableBlend();

            gui.pose().popPose();
        } catch (Exception e) {
            // Placeholder
            int scaledW = (int) (FRESCO_WIDTH * scale);
            int scaledH = (int) (FRESCO_HEIGHT * scale);
            gui.fill(x, y, x + scaledW, y + scaledH, 0xFF555555);
            gui.renderOutline(x, y, scaledW, scaledH, 0xFF888888);
            gui.drawCenteredString(font, "§8?", x + scaledW / 2, y + scaledH / 2 - 5, 0xFFFFFF);
        }
    }

    private void renderCharacterDetails(GuiGraphics gui, int mouseX, int mouseY) {
        // Кнопка назад
        int btnX = guiLeft + 5;
        int btnY = guiTop + guiHeight - 25;
        boolean hovered = mouseX >= btnX && mouseX < btnX + 70 && mouseY >= btnY && mouseY < btnY + 20;

        GuideTheme.drawButton(gui, font, btnX, btnY, 70, 20, tr("guide.maniacrev.back"),
                GuideTheme.PURPLE, hovered, false);

        // ИСПРАВЛЕНО: Рассчитываем точную высоту контента
        int contentStartY = guiTop + 35;
        int maxWidth = guiWidth - 30;

        // Временный Y для расчёта высоты
        int calculatedY = 0;
//
//        // Фреска
//        calculatedY += (int)(FRESCO_HEIGHT * 0.5f) + 10;

        // Имя
        calculatedY += 15;

        // Сложность
        calculatedY += 15;

        // Описание
        calculatedY += wrapText(selectedCharacter.getDescription(), maxWidth).size() * 11 + 10;

        // Теги
        if (!selectedCharacter.getTags().isEmpty()) {
            calculatedY += 12; // Заголовок
            for (String tag : selectedCharacter.getTags()) {
                String desc = TagRegistry.getTagDescription(tag);
                String fullText = "● " + TagRegistry.getTagDisplayName(tag) + ": " + desc;
                // ИСПРАВЛЕНО: Учитываем перенос длинных тегов
                calculatedY += wrapText(fullText, maxWidth - 5).size() * 11;
            }
            calculatedY += 10;
        }

        // Особенности
        if (!selectedCharacter.getCardFeatures().isEmpty()) {
            calculatedY += 12; // Заголовок
            for (CharacterClass.Feature feature : selectedCharacter.getCardFeatures()) {
                calculatedY += 11; // Название
                calculatedY += wrapText(feature.getDescription(), maxWidth - 30).size() * 11 + 5;
            }
            calculatedY += 10;
        }

        // Предметы
        if (!selectedCharacter.getItems().isEmpty()) {
            calculatedY += 12; // Заголовок
            for (CharacterClass.Item item : selectedCharacter.getItems()) {
                calculatedY += 11; // Название
                calculatedY += wrapText(item.getDescription(), maxWidth - 30).size() * 11 + 5;
            }
            calculatedY += 10;
        }

        // Дополнительные секции для конкретного персонажа
        calculatedY += extraSectionsHeight(selectedCharacter.getId(), maxWidth);

        // Рассчитываем максимальный скролл
        int visibleHeight = guiHeight - 65;
        int totalContentHeight = calculatedY;
        int maxScroll = Math.max(0, totalContentHeight - visibleHeight);

        // ИСПРАВЛЕНО: Ограничиваем скролл
        detailScrollOffset = Math.min(detailScrollOffset, maxScroll);

        // Область скролла
        gui.enableScissor(guiLeft + 5, guiTop + 35, guiLeft + guiWidth - 5, guiTop + guiHeight - 30);

        int y = contentStartY - detailScrollOffset;

        // Фреска (большая)
//        int frescoX = guiLeft + (guiWidth - (int)(FRESCO_WIDTH * 0.5f)) / 2;
//        renderFresco(gui, selectedCharacter, frescoX, y, 0.5f);
//        y += (int)(FRESCO_HEIGHT * 0.5f) + 10;

        // Имя
        String typeColor = selectedCharacter.getType() == CharacterType.SURVIVOR ? "§b" : "§c";
        gui.drawCenteredString(font, typeColor + "§l" + selectedCharacter.getName(),
                guiLeft + guiWidth / 2, y, 0xFFFFFF);
        y += 15;

        // Сложность
        gui.drawCenteredString(font, tr("guide.maniacrev.characters.difficulty", selectedCharacter.getDifficultyStars()),
                guiLeft + guiWidth / 2, y, 0xFFFFFF);
        y += 15;

        // Описание
        List<String> descLines = wrapText(selectedCharacter.getDescription(), maxWidth);
        for (String line : descLines) {
            gui.drawString(font, "§7" + line, guiLeft + 15, y, 0xFFFFFF, false);
            y += 11;
        }
        y += 10;

        // Теги
        if (!selectedCharacter.getTags().isEmpty()) {
            gui.drawString(font, tr("guide.maniacrev.characters.tags"), guiLeft + 15, y, 0xFFFFFF, false);
            y += 12;

            for (String tag : selectedCharacter.getTags()) {
                String desc = TagRegistry.getTagDescription(tag);
                String fullText = "§e● " + TagRegistry.getTagDisplayName(tag) + "§7: " + desc;

                // ИСПРАВЛЕНО: Переносим длинные теги
                List<String> tagLines = wrapText(fullText, maxWidth - 5);
                for (int i = 0; i < tagLines.size(); i++) {
                    gui.drawString(font, "§7" + tagLines.get(i), guiLeft + 20, y, 0xFFFFFF, false);
                    y += 11;
                }
            }
            y += 10;
        }

        // Особенности
        if (!selectedCharacter.getCardFeatures().isEmpty()) {
            gui.drawString(font, tr("guide.maniacrev.characters.features"), guiLeft + 15, y, 0xFFFFFF, false);
            y += 12;

            for (CharacterClass.Feature feature : selectedCharacter.getCardFeatures()) {
                gui.drawString(font, "§6● " + feature.getName(), guiLeft + 20, y, 0xFFFFFF, false);
                y += 11;

                List<String> featureLines = wrapText(feature.getDescription(), maxWidth - 30);
                for (String line : featureLines) {
                    gui.drawString(font, "§7  " + line, guiLeft + 25, y, 0xFFFFFF, false);
                    y += 11;
                }
                y += 5;
            }
            y += 10;
        }

        // Предметы
        if (!selectedCharacter.getItems().isEmpty()) {
            gui.drawString(font, tr("guide.maniacrev.characters.items"), guiLeft + 15, y, 0xFFFFFF, false);
            y += 12;

            for (CharacterClass.Item item : selectedCharacter.getItems()) {
                gui.drawString(font, "§b● " + item.getName(), guiLeft + 20, y, 0xFFFFFF, false);
                y += 11;

                List<String> itemLines = wrapText(item.getDescription(), maxWidth - 30);
                for (String line : itemLines) {
                    gui.drawString(font, "§7  " + line, guiLeft + 25, y, 0xFFFFFF, false);
                    y += 11;
                }
                y += 5;
            }
        }

        // ── Дополнительные секции для конкретного персонажа ──────────────────
        if (EXTRA_SECTIONS.containsKey(selectedCharacter.getId())) {
            y += 8;
            gui.fill(guiLeft + 15, y, guiLeft + guiWidth - 15, y + 1, GuideTheme.BORDER_SOFT);
            y += 6;
            y = renderExtraSections(gui, selectedCharacter.getId(), y, maxWidth);
        }

        gui.disableScissor();

        // ИСПРАВЛЕНО: Показываем индикатор только если есть что прокручивать
        if (totalContentHeight > visibleHeight) {
            GuideTheme.drawScrollHint(gui, font, guiLeft + guiWidth - 6,
                    guiTop + guiHeight - 5);
        }
    }

    @Override
    public void renderTooltip(GuiGraphics gui, int mouseX, int mouseY) {
        if (selectedCharacter == null && hoveredCharacter != null) {
            List<Component> tooltip = new ArrayList<>();
            tooltip.add(Component.literal("§e" + hoveredCharacter.getName()));

            String combatType = getCombatType(hoveredCharacter);
            if (combatType != null) {
                tooltip.add(Component.literal("§7" + combatType));
            }

            tooltip.add(Component.translatable("guide.maniacrev.click_details"));
            gui.renderComponentTooltip(font, tooltip, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            // Кнопка "Назад на главную"
            if (mouseX >= guiLeft + 5 && mouseX < guiLeft + 85 && mouseY >= guiTop + 10 && mouseY < guiTop + 28) {
                parent.switchPage(PageType.MAIN);
                return true;
            }

            // Кнопка "Назад к списку"
            if (selectedCharacter != null) {
                if (mouseX >= guiLeft + 5 && mouseX < guiLeft + 75 &&
                        mouseY >= guiTop + guiHeight - 25 && mouseY < guiTop + guiHeight - 5) {
                    selectedCharacter = null;
                    detailScrollOffset = 0;
                    return true;
                }
            }

            // Фильтры типа
            if (selectedCharacter == null) {
                int btnY = guiTop + 45;
                int btnWidth = 85;
                int spacing = 5;
                int startX = guiLeft + (guiWidth - (btnWidth * 3 + spacing * 2)) / 2;

                if (mouseY >= btnY && mouseY < btnY + 18) {
                    if (mouseX >= startX && mouseX < startX + btnWidth) {
                        currentFilter = null;
                        selectedTag = null;
                        scrollOffset = 0;
                        return true;
                    } else if (mouseX >= startX + btnWidth + spacing && mouseX < startX + (btnWidth + spacing) * 2) {
                        currentFilter = CharacterType.SURVIVOR;
                        selectedTag = null;
                        scrollOffset = 0;
                        return true;
                    } else if (mouseX >= startX + (btnWidth + spacing) * 2 && mouseX < startX + (btnWidth + spacing) * 3) {
                        currentFilter = CharacterType.MANIAC;
                        selectedTag = null;
                        scrollOffset = 0;
                        return true;
                    }
                }

                // Фильтр по тегам
                if (currentFilter != null) {
                    int tagY = guiTop + 70;
                    int tagX = guiLeft + 10 + font.width(tr("guide.maniacrev.characters.filter")) + 5;

                    for (String tag : getAvailableTags()) {
                        int tagWidth = font.width(TagRegistry.getTagDisplayName(tag)) + 8;

                        if (mouseX >= tagX && mouseX < tagX + tagWidth && mouseY >= tagY && mouseY < tagY + 16) {
                            selectedTag = selectedTag != null && selectedTag.equals(tag) ? null : tag;
                            scrollOffset = 0;
                            return true;
                        }

                        tagX += tagWidth + 3;
                        if (tagX > guiLeft + guiWidth - 50) {
                            tagX = guiLeft + 10;
                            tagY += 18;
                        }
                    }
                }
            }

            // Клик на персонажа
            if (hoveredCharacter != null && selectedCharacter == null) {
                selectedCharacter = hoveredCharacter;
                detailScrollOffset = 0;
                return true;
            }
        }
        return false;
    }

    /** Считает полную высоту контента детальной страницы персонажа. */
    private int calculateDetailHeight(CharacterClass character) {
        int maxWidth = guiWidth - 30;
        int h = 0;
        h += 15; // имя
        h += 15; // сложность
        h += wrapText(character.getDescription(), maxWidth).size() * 11 + 10;
        if (!character.getTags().isEmpty()) {
            h += 12;
            for (String tag : character.getTags()) {
                String desc = TagRegistry.getTagDescription(tag);
                h += wrapText("● " + TagRegistry.getTagDisplayName(tag) + ": " + desc, maxWidth - 5).size() * 11;
            }
            h += 10;
        }
        if (!character.getCardFeatures().isEmpty()) {
            h += 12;
            for (CharacterClass.Feature f : character.getCardFeatures()) {
                h += 11;
                h += wrapText(f.getDescription(), maxWidth - 30).size() * 11 + 5;
            }
            h += 10;
        }
        if (!character.getItems().isEmpty()) {
            h += 12;
            for (CharacterClass.Item item : character.getItems()) {
                h += 11;
                h += wrapText(item.getDescription(), maxWidth - 30).size() * 11 + 5;
            }
            h += 10;
        }
        // Доп. секции
        int extraH = extraSectionsHeight(character.getId(), maxWidth);
        if (extraH > 0) h += 8 + 6 + extraH; // разделитель + отступ + контент
        return h;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (selectedCharacter != null) {
            int maxScroll = Math.max(0, calculateDetailHeight(selectedCharacter) - (guiHeight - 65));
            detailScrollOffset = (int) Math.max(0, Math.min(maxScroll, detailScrollOffset - delta * 30));
        } else {
            List<CharacterClass> characters = getFilteredCharacters();
            int maxScroll = Math.max(0, characters.size() * (SCALED_FRESCO_HEIGHT + 10) - 150);
            scrollOffset = (int) Math.max(0, Math.min(maxScroll, scrollOffset - delta * 30));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (selectedCharacter != null && keyCode == 256) {
            selectedCharacter = null;
            detailScrollOffset = 0;
            return true;
        }
        return false;
    }

    private List<CharacterClass> getFilteredCharacters() {
        List<CharacterClass> characters = currentFilter != null
                ? CharacterRegistry.getClassesByType(currentFilter)
                : new ArrayList<>(CharacterRegistry.getAllClasses());

        if (selectedTag != null) {
            characters = characters.stream()
                    .filter(c -> c.getTags().contains(selectedTag))
                    .collect(Collectors.toList());
        }

        return characters;
    }

    private List<String> getAvailableTags() {
        return getFilteredCharacters().stream()
                .flatMap(c -> c.getTags().stream())
                .distinct()
                .sorted()
                .collect(Collectors.toList());
    }

    private String getCombatType(CharacterClass character) {
        if (character.getTags().contains("Ближний бой")) return TagRegistry.getTagDisplayName("Ближний бой");
        if (character.getTags().contains("Дальний бой")) return TagRegistry.getTagDisplayName("Дальний бой");
        return null;
    }

    private boolean isMouseOverCharacter(int mouseX, int mouseY, int x, int y, int width, int height, int minY) {
        return mouseX >= x && mouseX < x + width
                && mouseY >= y && mouseY < y + height
                && mouseY >= minY && mouseY < guiTop + guiHeight - 10;
    }
}
