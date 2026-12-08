package org.example.maniacrevolution.character.maniac;

import org.example.maniacrevolution.character.CharacterClass;
import org.example.maniacrevolution.character.CharacterType;
import org.example.maniacrevolution.item.DeathScytheItem;

public class DeathClass extends CharacterClass {

    public DeathClass() {
        super("death", "Смерть", CharacterType.MANIAC,
                "Memento mori",
                10, 5); // ID для scoreboard

        // Тэги
        addTag("Прогресс");
        addTag("Мобильность");
        addTag("Неожиданность");
        addTag("Ближний бой");

        // Особенности
        addFeature("Рабочие будни", "Видит сквозь стены в радиусе 7 блоков выживших со здоровьем ниже половины текущего максимума");
        addFeature("Судный час", "[Активная КД " + DeathScytheItem.TELEPORT_COOLDOWN_SECONDS
                + "] Телепортируется к случайному выжившему.");
        addFeature("Смертельная гонка", "Каждое убийство усиливает урон на 2");

        // Предметы
        addItem("Коса смерти", "1 урон");
        addItem("Броня смерти", "7 брони + телепортация");
    }
}
