# ParaQ 3.4 — StoryMode (оқу демонстрациясы)

Негізгі кітапхана функциялары ParaQ 3.3 нұсқасынан сақталды. Қосылған StoryMode: Ромеоны 4 маңызды шешімде басқару, 3 аяқталу, бірнеше өтуді сақтау, қазақша/орысша/ағылшынша интерфейс, AI болмаса жергілікті демо-сценарий.

**Үш тілдегі толық кітап мәтіндері:** EN және RU админ панелінен тегін қоғамдық дереккөздерден импортталады, KK үшін бөлек толық аударманы жүктеу қажет (немесе `tools/translate_romeo_kz.py` арқылы API көмегімен жасауға болады). Түпнұсқа тек ағылшын тілінде. Орысша және қазақша — аудармалар. Қосымша егжей-тегжей: `STORYMODE_NUSKAULYK_KK.md`.

---

# ParaQ Next — Java / Spring Boot + PostgreSQL

**Separate replacement project**, designed from the known ParaQ v2 functionality and agreed UI requirements. The original ParaQ v2 source ZIP was not retrievable into the working environment, so this is an independently implemented version, **not a verified in-place upgrade of v2**. Do not run it against the current production database without a reviewed migration and backup.

## Implemented

- Responsive interface for phone and desktop, bottom navigation on phones, collapsible catalog filters
- Library-themed, low-contrast light/dark/soft UI, separate sepia/light/dark reading mode, font size + scroll progress
- Kazakh/Russian/English UI and optional translated title fields
- Login/register (Spring Security + BCrypt, session authentication, CSRF), reader profile (full name, phone, optional email/address), password update
- Physical reservations using calendar dates (today + next 2 days); reservation IDs for issue/return, cancellation and single renewal
- Waitlist with automatic offers upon returns/cancellations and daily expiration processing
- Favorites, ratings/reviews, online TXT/PDF/EPUB reader with reading progress
- Role-separated admin panel: overview, books, reader accounts, staff, reports, audit logs
- Staff panel separate from admin: loans by reservation ID, returns and damaged/lost status
- Reader ban/unban (temporary/permanent); anonymized removal if no active loans; staff activation/deactivation
- E-book bytes stored in the SQL database instead of the server's ephemeral local disk
- Non-destructive schema creation on startup, seeded demo books and original reading example

## Run on Windows

1. Install Java 21 and Maven 3.9+. Run `java -version` and `mvn -version`.
2. Extract the ZIP and open the `ParaQ_Next` folder (contains `pom.xml`).
3. On Windows, stop any running ParaQ process, then double-click **`ADMIN_SETUP_WINDOWS.bat`**.
   It prompts for a private admin login (default `admin`) and a password twice, then runs the server.
   This script can **create** the first administrator OR **reset** a previously created admin
   without deleting books, reservations or readers. The password is never hardcoded into the source.
4. Visit `http://localhost:8080`. Log in with the values entered in the setup window.
   On subsequent runs use `START_WINDOWS.bat`; you do not need to reset the admin each time.

   Manual alternative for experienced users:
   ```powershell
   $env:PARAQ_ADMIN_USERNAME="admin"
   $env:PARAQ_ADMIN_PASSWORD="YOUR_PRIVATE_PASSWORD_WITH_6_PLUS_CHARACTERS"
   $env:PARAQ_ADMIN_RESET="true" # Only for the single recovery run
   mvn spring-boot:run
   ```
   Clear `PARAQ_ADMIN_RESET` and `PARAQ_ADMIN_PASSWORD` from the shell after this run.
   Do not put secrets into GitHub, log files or screenshots.

5. Register a test reader account. Add a phone number in Profile to test a physical reservation. The seeded e-books are original short stories (for example «Таңғы кітапхана»).

## Update existing ParaQ 3.3 on GitHub/Render

Use `ParaQ_3_3_NoQR_GitHub.zip`, replace `src` and `pom.xml` in the existing GitHub repository, and **delete** `src/main/java/kz/paraq/QrScanner.java` and `src/test/java/kz/paraq/QrScannerTest.java` from GitHub. Keep the existing Dockerfile, Render web service and PostgreSQL database.

Take a database backup first. On deployment, schema initialization removes only the obsolete QR column from existing reservations, not the reservation rows.

## Testing status

Static frontend syntax is checked with `node --check`; Java compilation/integration testing requires Maven dependencies. The current environment has Java 21 but no Maven and no access to Maven Central, so a successful full Spring Boot build or live deployment cannot be claimed here.


## ParaQ 3.3.1 — QR функциясы өшірілген

Қызметкер панелінде QR сканері жоқ. Броньдың нөмірі (ID) бойынша кітап беріледі немесе қайтарылады. Оқырман өзінің «Менің кітаптарым» бөлімінде бронь нөмірін көреді.

`schema.sql` ескі 3.3 кестесінен `qr_code` бағанын жояды, **броньдардың жолдары мен аккаунттар сақталады**. Бұл схема миграциясының алдында PostgreSQL сақтық көшірмесін жасаған дұрыс. Жаңа Render қызметі немесе дерекқор ашылмайды; қолданыстағы 3.3 қызметін жаңартамыз.

Ескірген GitHub-тағы `QrScanner.java` пен `QrScannerTest.java` файлдарын жүктегенде міндетті түрде өшіру керек. Жаңа кодта ZXing тәуелділігі жоқ.

**Тексерілгені:** Node.js көмегімен frontend JavaScript синтаксисі; SQL және Java кодтарының статикалық тексерулері. Бұл ортада Maven жоқ, сондықтан толық Java құрастыруы мен нақты Render дерекқорындағы миграция іске қосылып тексерілген жоқ.


## ParaQ Passport + Quest + Time Capsule (3.5)

This release adds an integrated reader passport at `/#passport`, accessible from the homepage, desktop navigation, and profile. StoryMode files and endpoints are unchanged.

* **Passport**: automatically calculates XP, levels and milestones from real reading/borrowing/review/favorites activity. No AI or paid external API.
* **Quest**: nine fixed one-time reading missions, automatically complete when the existing database activities satisfy the requirements. XP is recalculated from the current qualifying records (not a spendable balance).
* **Time Capsule**: one private prediction per book, created before finishing it. Revealed automatically after online reading reaches 100% or a physical book has status `RETURNED`. The server does not disclose sealed predictions in the API.
* New isolated Spring controller: `ReaderPassportController.java`; database table `reading_capsules`. The previous tables remain unchanged.
* The existing StoryMode is left as it was. No new environment variables are required.
* New API endpoints: `GET /api/passport/status`, `POST /api/passport/capsules/{bookId}` (authenticated + CSRF protected).

**Deployment:** keep the existing Render service and PostgreSQL instance. Back up PostgreSQL before deploying. The first startup creates the additional table using `schema.sql`. No existing data is deliberately removed by this change.

**Tests:** `mvn test` with Java 21. This runtime may not have Maven installed, so run the Maven tests via a machine with Maven or your CI before claiming production readiness.
