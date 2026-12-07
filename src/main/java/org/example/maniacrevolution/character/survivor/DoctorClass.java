package org.example.maniacrevolution.character.survivor;

import org.example.maniacrevolution.character.CharacterClass;
import org.example.maniacrevolution.character.CharacterType;

public class DoctorClass extends CharacterClass {
    public DoctorClass() {
        super("doctor", "Доктор", CharacterType.SURVIVOR,
                "Врача вызывали?",
                5, 3); // ID для scoreboard

        // Тэги
        addTag("Поддержка");
        addTag("Живучесть");

        // Особенности
        addFeature("Большой брат", "Может видеть сколько у кого осталось здоровья");
        addFeature("Спасибо папаша", "Пока действует медицинская маска, доктор делит входящий урон с ближайшим союзником.");

        // Предметы
        addItem("Бинты", "5 штук");
        addItem("Медицинский планшет",
                "Показывает здоровье выживших и кто из них ещё жив. Позволяет отслеживать тяжело раненого союзника.");
    }
}
