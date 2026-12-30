# Мир Maniac Revolution

В Minecraft 1.20.1 с полной сборкой откройте «Создать новый мир» → «Мир» → «Тип мира» и выберите **Maniac Revolution**. Обычная генерация остаётся доступной. Minecraft может показать предупреждение об экспериментальных настройках мира из-за дополнительных измерений.

Для нового выделенного сервера укажите в `server.properties` свободное имя мира и включите командные блоки.

```properties
level-name=revolution
level-type=maniacrev:revolution
enable-command-block=true
```

При первом создании мод записывает готовые регионы, команды и начальные настройки из встроенного архива. Лобби находится в `minecraft:overworld`. Измерения `maniacrev:mansion`, `maniacrev:pizzeria`, `maniacrev:fort`, `maniacrev:polis` и `maniacrev:castle` используют пустую генерацию. Нижний мир и Энд сохраняют стандартную генерацию. Обновление JAR не заменяет регионы уже созданных миров.

Используйте тот же набор модов, с которым строились карты. В частности, предметы SecurityCraft, CGM и Spartan Weaponry нужны игровым функциям датапака. Если открыть карту без зависимостей, Minecraft может потерять неизвестные блоки при сохранении.

## Обновление шаблона

Закройте Minecraft. Для скриптов нужны Python 3.10+ и nbtlib 2 с NumPy. Из корня проекта выполните команды, подставив путь к экспорту и новое имя промежуточного каталога.

```powershell
python tools/split_world.py "D:\exports\new_world2" "run\template-v2"
python tools/pack_world.py "run\template-v2"
.\gradlew.bat build -PwithVeil=true --no-daemon
```

Упаковывайте свежий результат переноса до первого запуска. Скрипт выбирает регионы и игровые данные, очищает составы команд и отбрасывает личные счета игроков. Файлы игроков, статистика и исходный `level.dat` в архив не входят. При изменении границ построек обновите `LOBBY` и `ARENAS` в `tools/split_world.py`.

Проверка пресета создаёт отдельный мир в `run/revolution-tests` и проверяет регистрацию, лобби, арены, команду выживших, функцию ожидания и компьютер.

```powershell
.\gradlew.bat -I tools/revolution-gametest.gradle runGameTestServer -PwithVeil=true --no-daemon
```
