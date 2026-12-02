# UML және кодтың сәйкестігі

Негізгі диаграммалар: `use-case.png`, `class.png`, `sequence.png`. Әрқайсысының өңделетін `.puml` және масштабталатын `.svg` нұсқасы бар. Қосымша `database` диаграммасы `src/main/resources/schema.sql` кестелерін көрсетеді. Үлкен class диаграммасын SVG арқылы үлкейтіп қарау ыңғайлы.

PlantUML арқылы қайта шығару:

```bash
java -jar plantuml.jar -tpng docs/uml/*.puml
java -jar plantuml.jar -tsvg docs/uml/*.puml
```

Graphviz орнатылған болуы керек. Суреттер PlantUML 1.2024.8 арқылы шығарылған.

| Диаграмма | Кодтағы байланысы |
|---|---|
| Use case | WebServer маршруттары және FitnessService public операциялары |
| Class | `kz.invictus` пакеттеріндегі нақты класстар/интерфейстер; негізгі өрістер мен операциялар |
| Sequence | `FitnessService.cancel → SqliteStore.write → GroupClass.cancel/promote → NotificationService.send` |
| Database | users, memberships, classes, bookings, visits, notifications |

Class диаграммасы getter/constructor және барлық private helper әдісін түгел қайталамайды. Schedule бастапқы апталық домен API-сі ретінде сақталған; веб интерфейс нақты күн/уақыты бар GroupClass объектілерін пайдаланады. Notification — Java record, жеке email/SMS сервисі жоқ. SqliteStore Repository<T>-ді implement етпейді: транзакциялық агрегатты сақтайды; InMemoryRepository<T> Repository<T>-ді implement етеді.

Sequence сценарийінде рөл cookie сессиясынан алынады. Орынды босату, жарамды кезектегіні жазу және хабарлама қосу бір транзакцияда. Қалған кезек тазаланбайды. Бастапқы ескі суреттер `docs/archive/` ішінде тарихи материал ретінде сақталған; ағымдағы код үшін осы бумадағы диаграммаларды қолданыңыз.
