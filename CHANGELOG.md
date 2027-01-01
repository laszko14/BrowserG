# Changelog

Zmiany w BrowserG. Historia upstreamu (ClintGecko) znajduje się niżej, w sekcji „Historia ClintGecko".

---

# 0.9.109 (versionCode 118)

- „Wygląd” > „Nawigacja” > „Margines wysuwania szuflad”: guziki − i + ustawiają, jak daleko od boku ekranu można zacząć wysuwać szuflady w poziomie (20–120, domyślnie 40). Kolor przy bokach pokazuje margines na żywo w prawdziwej wielkości.

# 0.9.108 (versionCode 117)

- Panel zakładek (szuflada z prawej) ma guzik „+”: „Bieżąca strona” zapisuje otwartą stronę, a „Wklej link” pozwala podać własny adres. Zakładka trafia do folderu otwartego w panelu.
- Każda zakładka w panelu ma menu (trzy kropki albo przytrzymanie): „Edytuj” zmienia nazwę, adres i folder, „Usuń” kasuje ją po potwierdzeniu.
- W poziomie szuflady można wysuwać także z pustego pasa przy aparacie, na całej jego wysokości, a przy obu bokach z odstępem miejsce na palec na stronie jest dwa razy szersze. W pionie nic się nie zmienia.

# 0.9.107 (versionCode 116)

- Pływający Play nie próbuje już otwierać filmu, którego nie ma na stronie. Działo się tak, gdy strona wczytała ramkę odtwarzacza od nowa, np. po reklamie; pomagało dopiero odświeżenie.
- Gdy strona nie otworzy filmu w ciągu 2 sekund, pojawia się komunikat i lista multimediów, a „Logi” zapisują przyczynę.

# 0.9.106 (versionCode 115)

- Kolejność przycisków obok adresu jest taka sama jak na liście w „Dostosuj pasek narzędzi”. „+” (nowa karta) i Multimedia nie mają już stałego miejsca: można je przeciągać jak pozostałe, a „+” także wyłączyć.

# 0.9.105 (versionCode 114)

- Pole adresu stoi po prawej stronie, a przyciski po lewej, żeby łatwiej sięgać je lewą ręką. Stronę zmienia przełącznik „Pole adresu po prawej” w „Dostosuj pasek narzędzi” > „Pasek adresu”.

# 0.9.104 (versionCode 113)

- Przyciski obok paska adresu mają własne tło, większe pole dotyku i większe, prostsze ikony. „Zamknij kartę” to teraz ramka karty z krzyżykiem.
- Nowe przyciski „Wstecz” i „Odśwież” (w trakcie wczytywania: zatrzymaj). Włącza się je w „Dostosuj pasek narzędzi” > „Pasek adresu”; domyślnie są wyłączone.
- Pole adresu zwęża się do około połowy dotychczasowej szerokości, gdy przybywa przycisków. Wąskie pole pomija „https://” i „www.”.
- „Szukaj wideo” jest w menu pod trzema kropkami, na początku listy.

# 0.9.103 (versionCode 112)

- Przy schowanym pasku stanu otwarcie klawiatury nie pokazuje już białej belki u góry, która przy zamykaniu zjeżdżała po ekranie. Wykrywanie klawiatury przestawało działać po otwarciu pierwszej karty. Na czas pisania widać zwykły pasek stanu; chowa się dopiero, gdy klawiatura zjedzie.

# 0.9.102 (versionCode 111)

- W tle zostają wczytane najwyżej 2 karty (wcześniej do 6), a w telefonie z małą pamięcią 1. Dotyczy ustawienia „Auto” w „Zwiększanie wydajności” > „Karty w tle”; własna liczba działa jak dotąd. Karta uśpiona wczytuje się ponownie po wejściu na nią.
- Przeglądarka co 20 sekund sprawdza wolną pamięć i gdy zaczyna jej brakować, usypia karty w tle. Od Androida 14 system nie ostrzega o tym działającej aplikacji.
- Nadmiarowe karty usypiają się chwilę po przełączeniu, a nie w jego trakcie.
- Wykrywanie filmów sprawdza tylko nowe fragmenty strony i czeka na wolną chwilę. Wcześniej po zmianach na stronie przeglądało ją co 1,5 sekundy w całości.
- Wykrywanie dolnego paska strony sprawdza tylko elementy na dole ekranu, a nie wszystkie na stronie.
- W ramkach (reklamy, osadzone odtwarzacze) działa mniej skryptów przeglądarki, a pozostałe uruchamiają się razem.

# 0.9.101 (versionCode 110)

- Film dotknięty na stronie, na której reklama przejmuje linki, otwiera się w tej samej karcie. Wcześniej otwierał się w nowej, a stara karta zostawała.
- Przeglądarka rozpoznaje taką stronę po pierwszej próbie podmiany karty: nowa karta od razu się zamyka, a film wraca do starej. Przy następnych filmach nowa karta już nie powstaje. Pamięta to do zamknięcia aplikacji.
- Otwieranie w nowej karcie z menu po przytrzymaniu linku i okna innych stron, np. logowania, działają bez zmian. Wyłącza to ten sam przełącznik „Nie pozwalaj reklamom podmieniać karty”.

# 0.9.100 (versionCode 109)

- „Badaj odtwarzacz strony”: odpowiedzi, których rozmiaru serwer nie podał, nie znikają już z wyniku. Wcześniej mogły dać błędną ocenę F („film nie przychodzi zwykłymi żądaniami strony”).
- Log opisuje też listy jakości wpisane w listę główną: liczbę i kompletność części, rodzaj adresów, liczbę serwerów i metodę klucza. Podaje, ile części pobrało samo okno strony.
- Odszyfrowywanie danych przez stronę nie jest już nazywane potwierdzonym szyfrowaniem filmu. Nieznany format pozostaje nierozpoznany.
- Do pliku nadal nie trafiają adresy, klucze, tokeny ani ciasteczka. Badanie jest domyślnie wyłączone. Play, odtwarzacz i MpvG działają bez zmian.

# 0.9.99 (versionCode 108)

- Okno „Logi”: nowy przełącznik „Badaj odtwarzacz strony”, domyślnie wyłączony. Podczas zapisu sprawdza, skąd odtwarzacz strony bierze film: z listy w sieci, z listy w pamięci strony, z samych części, ze zwykłego pliku czy inną drogą. Wynik jest w podsumowaniu logu.
- Szyfrowanie jest podawane tylko wtedy, gdy zostało potwierdzone. Gdy film nie ruszy, log mówi „brak danych diagnostycznych”.
- Do pliku trafiają same liczby i rodzaje danych, bez adresów, kluczy i filmu. Play, lista multimediów i MpvG działają bez zmian.

# 0.9.98 (versionCode 107)

- „Szukaj wideo”: dane filmów wczytują się same do końca listy. Gdy strona po kilkunastu filmach zaczyna odmawiać albo zrywać połączenia, aplikacja robi przerwę, zwalnia i czyta dalej. Wcześniej kończyła i trzeba było klikać „Wczytaj pozostałe filmy”.
- Przycisk zostaje tylko wtedy, gdy strona nie odpowie po pięciu przerwach z rzędu albo wczytywanie zostało przerwane „×”.
- Jedno nieudane zapytanie do WordPressa jest ponawiane, zamiast otwierać każdy film osobno.

# 0.9.97 (versionCode 106)

Szybsza i lżejsza wyszukiwarka wideo: aktorki, tytuł, tagi i kategorie.

- Usunięte wytwórnie i opisy filmów: szukanie, filtry, ustawienia stron, „Sprawdź stronę” i zapis w pamięci. Stare wpisy historii z wytwórnią nadal się otwierają. Słowa w filtrach pochodzą teraz tylko z tytułów.
- Tagi, aktorki i kategorie wczytują się od razu, gdy dana strona skończy szukać, bez czekania na pozostałe strony.
- Z jednej strony czyta się 4–8 filmów naraz (wcześniej 2–4), z krótszymi przerwami. Gdy serwer nie nadąża, tempo samo spada, a aplikacja pamięta, ile wytrzymał.
- Strony na WordPressie oddają dane do 90 filmów w jednym krótkim zapytaniu, bez treści i zajawek, po trzy zapytania naraz.
- Po trzech pierwszych filmach aplikacja wie, jaka część kodu strony zawiera dane, i dalej analizuje tylko ją. Gdy czegoś brakuje, czyta stronę całą.
- Film otwierany jest tylko wtedy, gdy brakuje mu tagów, kategorii lub potwierdzenia aktorki. Dokładna data jest czytana dopiero przy sortowaniu według daty.
- Dalsze strony wyników pobierają się do czterech naprzód, a pamięć mieści 12 000 filmów (wcześniej 4000).
- Nowe sortowanie „Losowo”. Ponowne wybranie miesza listę od nowa.

# 0.9.96 (versionCode 105)

Kategorie w „Szukaj wideo” i szukanie dopasowane do każdej strony.

- Kategoria jest piątym rodzajem szukania, obok aktorki, tytułu, tagu i wytwórni. Ma pomarańczowy kolor, własne etykiety w polu, historię i sekcję w filtrach wyników.
- Po wybraniu jednej strony widać listę jej kategorii z liczbą filmów, jeśli strona ją podaje. Dotknięcie kategorii od razu pokazuje jej filmy, prosto z działu strony, a kolejne dochodzą przy przewijaniu. Nad listą jest licznik, np. „Filmy z kategorii: 120 z 3000”.
- Do kategorii można dodać aktorkę, tag, wytwórnię lub słowa z tytułu, w dowolnej kolejności. BrowserG korzysta z filtrów strony, WordPressa, działów albo danych filmu. Czego nie da się potwierdzić, trafia do niepewnych.
- Rodzaj, którego wybrana strona nie ma, nie pokazuje się na przyciskach, a jeszcze nieznany ma dopisek „niesprawdzone”. Można to zmienić ręcznie: ustawienia strony, „Co można szukać”.
- Spis kategorii i najpopularniejszych nazw odświeża się co tydzień albo przyciskiem „Odśwież spis strony”. Leży tylko w telefonie i znika razem ze stroną lub przy czyszczeniu historii.
- Kategorie są teraz oddzielone od tagów w wynikach, filtrach i danych filmów.
- „Sprawdź stronę” i „Dokładny test strony” sprawdzają też kategorie, ich drugą stronę oraz łączenie z aktorką i tagiem.

# 0.9.95 (versionCode 104)

- Nowa ikona aplikacji: niebieski globus z pierścieniem, także w wersji jednobarwnej dla ikon w kolorze motywu.
- Dolny pasek: czynność „Zakładka” nazywa się teraz „Dodaj do zakładek” i jednym dotknięciem zapisuje otwartą stronę w głównym folderze zakładek. Nie pyta o folder, nie dodaje strony drugi raz i nie usuwa zakładki.
- Pasek grupy kart: zamiast nazwy grupy jest tylko kropka w jej kolorze i liczba stron, więc mieści się więcej kart.

# 0.9.94 (versionCode 103)

- Szybszy build APK w GitHub Actions. Pobrane biblioteki zostają między buildami (wcześniej nowy numer wersji kasował trafienie w pamięć podręczną), a testy jednostkowe i lint wydania działają tylko po zaznaczeniu `full_check`. Podpis i kod aplikacji bez zmian.
- Akcje w workflow i obraz systemu mają przypięte wersje. Usunięto `ccache`: jego instalacja trwała dłużej niż kompilacja C++.

# 0.9.93 (versionCode 102)

- VK (vkvideo.ru, vk.com, vk.ru, także odtwarzacz VK na innych stronach): BrowserG znajduje całe pliki MP4 z dźwiękiem w różnych jakościach i to je przekazuje do MpvG. Wcześniej widział tylko listę DASH, której MpvG nie otwiera, i kawałki filmu.
- Kawałki filmu wybrane w adresie (`bytes=0-7168`) nie trafiają już na listę multimediów jako osobne filmy. Dotyczy wszystkich stron.
- Play wybiera listę DASH dopiero, gdy nie ma innego adresu tego samego filmu.
- Gdy nie uda się odczytać rozmiaru obrazu z pliku, jakość wynika z podpisu, np. „720p”.

# 0.9.92 (versionCode 101)

- Workflow „Build signed APK”: artefakt to sam plik APK, bez ZIP-a, np. `BrowserG-v0.9.92-101-abc1234.apk`. Wersje na inny procesor mają go w nazwie, a wybór `all` (kilka plików) nadal daje ZIP. Kod aplikacji bez zmian.

# 0.9.91 (versionCode 100)

- Blokada podmiany karty pilnuje karty aż do następnego dotknięcia strony, a nie tylko 5 sekund. Skrypt reklamy bywa wstrzymany w tle i kończył sztuczkę dopiero po powrocie do karty.
- Dotknięcie, którym strona otworzyła okno, nie usprawiedliwia już przejścia na reklamę.
- Test reklam i okien opisuje też to, co dzieje się w otwartych oknach: dotknięcia, skrypty, podmiany i chwilę zamknięcia przez dodatek. Zatrzymana reklama nie jest już pokazywana jako odwiedzona strona.

# 0.9.90 (versionCode 99)

Reklama nie podmieni karty, z której otwierasz film.

- Gdy strona otworzy okno i w ciągu 5 sekund sama, bez dotknięcia, chce przejść na obcą stronę, przeglądarka ją zatrzymuje. Karta zostaje na miejscu, a pasek na dole ma „Otwórz” na wypadek pomyłki.
- Drugie takie samo okno w ciągu sekundy i kopia bieżącej strony nie otwierają się.
- Wyłącznik „Nie pozwalaj reklamom podmieniać karty” jest w ustawieniach obok „Pozwól rozszerzeniom obsługiwać wyskakujące okna”, domyślnie włączony.
- Test reklam i okien pokazuje, czy podmiana karty doszła do skutku, rozpoznaje więcej sieci i nie nazywa przejętego filmu zwykłym linkiem.

# 0.9.89 (versionCode 98)

Test reklam i okien: menu z trzema kropkami, „Logi”, „Test reklam i okien”.

- Wczytuje bieżącą stronę od nowa i do „Zakończ” zapisuje, co się na niej dzieje: każdą próbę otwarcia okna, powód (np. niewidoczna nakładka, przejęty link, brak dotknięcia), skrypt, który okno otworzył, i dokąd ono prowadziło.
- Pokazuje też sieci reklamowe i to, co zablokowały dodatki, obce ramki, banery, pływające okienka oraz podmianę karty ze stroną.
- Na końcu jest krótkie podsumowanie i reguły do wypróbowania w uBlock Origin. Pełny raport trafia do Pobranych i na listę w oknie „Logi”.
- Raport zawiera nazwy stron i serwerów, bez pełnych adresów, tytułów i ciasteczek. Test nie działa w incognito i niczego nie blokuje.

# 0.9.88 (versionCode 97)

- „Pozwól rozszerzeniom obsługiwać wyskakujące okna” działa tylko wtedy, gdy włączony jest prawdziwy bloker reklam, np. uBlock Origin, AdGuard albo Adblock Plus. Wcześniej za bloker uchodził też Violentmonkey, więc przy wyłączonym uBlock Origin obce okna otwierały się bez pytania. Teraz przeglądarka wtedy pyta.

# 0.9.87 (versionCode 96)

Szukaj wideo pokazuje kolory znaczników.

- Oznaczony film ma na miniaturze ramkę w kolorze swojego znacznika, na liście wyników i w menu filmu. Kolory i grubość ramki są te same co na stronach.
- Film z kilku stron ma ramkę, gdy oznaczono go na którejkolwiek z nich.
- To tylko podgląd: w wyszukiwarce nie można oznaczać. Kolory odświeżają się po powrocie na ten ekran.

# 0.9.86 (versionCode 95)

- Dodatki mogą zamykać karty. Wcześniej przeglądarka odmawiała każdej takiej prośbie, więc okno z reklamą rozpoznane przez uBlock Origin zostawało otwarte. Teraz znika, a przeglądarka wraca do strony, z której się otworzyło.
- Działa w każdej karcie, także w incognito i dla dodatku zainstalowanego w trakcie działania przeglądarki. Karty przypięte są chronione i dodatek ich nie zamknie.
- Zwykła karta zamknięta przez dodatek trafia do ostatnio zamkniętych (poza incognito). Okna otwarte przez stronę tam nie trafiają.

# 0.9.85 (versionCode 94)

Szukaj wideo ma nowy wygląd całości.

- Wyniki: strzałka i etykiety są w jednym wierszu, a pod nimi liczba filmów i trzy przyciski: „Filtry”, kolejność i strony. Włączone filtry widać pod przyciskami, a dotknięcie zdejmuje jeden z nich. Komunikaty zajmują jeden wiersz.
- Trzy wielkości miniatur: małe, średnie i duże. Wybór jest pod przyciskiem kolejności i w ustawieniach.
- Film z kilku stron ma „4 strony” do rozwinięcia, a po rozwinięciu ikony otwarcia i MPV przy każdej stronie.
- „Filtry”, kolejność i strony otwierają się przy dolnej krawędzi. W filtrach są gotowe długości, najczęstsze tagi i wytwórnie, a „Pokaż N filmów” od razu podaje liczbę. Wszystkie tagi, słowa i wytwórnie mają pełny ekran z polem szukania.
- Strony: zaznaczanie kilku naraz i stan każdej z nich, a przy błędzie powód, „Ponów” i „Otwórz stronę”. Nowo zaznaczone strony są przeszukiwane dopiero po „Szukaj na N stronach” albo po zamknięciu okna.
- Wpisywanie: najpierw rodzaj, potem tekst. Ostatnio szukane są od razu pod polem, a wiersz „Szukam na” otwiera wybór stron. Dotknięcie etykiety pozwala zmienić jej rodzaj, poprawić ją albo usunąć. Pierwszą stronę można dodać wprost z tego ekranu.
- Menu filmu: miniatura, opis, „MPV” i „Otwórz film” na górze, pod nimi grupy kart i kopiowanie adresu.
- Brak wyników: podpowiedzi, bez której etykiety spróbować, i szukanie na wszystkich stronach. Gdy wszystko ukryły filtry, jest „Wyczyść filtry”.
- Ustawienia podzielone na ekrany: Strony, Wyniki i dopasowanie, Łączenie tych samych filmów, Szybkość i dane filmów. Pod nazwą każdego widać jego obecny stan.
- Każda strona ma własny ekran: wynik sprawdzenia z paskiem kroków, nazwa, adres, wskazywanie filmów, testy z logiem i ustawienia zaawansowane. Zmiany zapisują się od razu.
- „Dodaj stronę”: adres, strona otwarta w przeglądarce albo ręcznie wpisany adres wyszukiwania.
- „Wyczyść historię wyszukiwań” w ustawieniach pyta o zgodę i usuwa też zapamiętane nazwiska, tagi i opisy, tak jak na ekranie wpisywania. Log ostatniego szukania można skopiować także z ustawień.
- „Sprawdź wszystkie” pomija strony usunięte w trakcie i bierze ich aktualny adres.

# 0.9.84 (versionCode 93)

- Szukaj wideo: sortowanie „Najnowsze” i „Najstarsze” według daty dodania filmu, w oknie sortowania i jako sortowanie domyślne w ustawieniach.
- Data dodania jest widoczna przy każdym filmie, a po rozwinięciu pozycji osobno dla każdej strony. Gdy strona podaje tylko „7 miesięcy temu”, data jest oznaczona jako przybliżona. Film z kilku stron ma najwcześniejszą z dat, a przy scalaniu po samej długości datę pokazanego filmu.
- Filmy bez daty są na końcu listy, pod nagłówkiem „Bez daty”.
- Data jest czytana z listy wyników, ze strony filmu i z WordPressa. Filmom zapamiętanym wcześniej uzupełnia się sama po szukaniu. Data zmiany wpisu i data otwarcia strony nie są brane za datę dodania.
- Lista nie przestawia się w trakcie przeglądania: nowe daty czekają na „Ułóż”, a sama układa się tylko wtedy, gdy widać jej początek.
- „Sprawdź stronę” sprawdza datę dodania, a „Dokładny test strony” zapisuje miejsce i zapis dat oraz przyciski sortowania, bez samych dat.

# 0.9.83 (versionCode 92)

- Szukaj wideo, okno tagów: u góry jest przełącznik „Tagi”, „Słowa z opisu”, „Wytwórnie”, więc do słów z opisu nie trzeba przewijać całej listy tagów. Pod każdą nazwą widać, ile pozycji znaleziono i ile jest wybranych. Okno pamięta ostatnio wybraną grupę.
- Do słów z opisu liczą się też słowa z tytułów filmów. Tytuł jest znany od razu, więc takie słowa widać bez czekania na wczytanie opisów.
- Po kliknięciu „Szukaj” same wczytują się tagi i opisy wszystkich znalezionych filmów, także przy „Wszystkich” stronach (wcześniej tylko część). To, co się nie udało, jest raz ponawiane. Postęp pokazuje „Wczytane X z Y”, a „×” przerywa.
- Strona, która przestała odpowiadać (8 błędów z rzędu), nie blokuje już dalszego wczytywania. Aplikacja pamięta dane 4000 filmów zamiast 2000.

# 0.9.82 (versionCode 91)

- Szukaj wideo, słowa z opisów: wpisane litery mogą być w środku słowa, więc „ham” znajduje też „łyżkahamłyżka”. Słowa zaczynające się od wpisanych liter są wyżej.
- Opisy wszystkich stron tego samego filmu wczytują się za jednym razem, bez ponownego dotykania „Wczytaj opisy pozostałych filmów”.
- Jedno zerwane połączenie nie spowalnia już wczytywania do jednej strony co ponad sekundę, a kolejne partie zaczynają od wypracowanego tempa.
- Dokładny test strony nie bierze już tytułu innego filmu za nieznany dział.

# 0.9.81 (versionCode 90)

- Szukaj wideo, słowa z opisów: po wpisaniu dwóch liter brakujące opisy wczytują się same, a nagłówek grupy pokazuje, z ilu filmów opis jest już znany.
- Opisy zapamiętane w starszych wersjach były ucinane; teraz są doczytywane w całości, ale dopiero wtedy, gdy szukasz w nich słów.
- Opis jest czytany też z wiersza „Description:” na stronie filmu, a gdy strona podaje w danych tylko jego początek, brana jest dłuższa wersja.
- WordPress: przy szukaniu słów pobierana jest cała treść wpisu zamiast ok. 55 pierwszych słów.
- Strony filmów z szybkich serwerów są czytane częściej. Gdy serwis poprosi o przerwę, wyszukiwarka czeka 10 sekund i próbuje jeszcze raz wolniej, zamiast od razu kończyć.
- Logi: liczba znanych opisów, a w dokładnym teście strony miejsca, w których jest opis, i jego długość.

# 0.9.80 (versionCode 89)

- Szukaj wideo, okno wytwórni i tagów: po wpisaniu co najmniej dwóch liter pokazuje też słowa z opisów filmów, które się tak zaczynają, np. „ham” znajduje „hamulec” i „hamulcowy”. Wybrane słowo działa jak wybrany tag: wystarczy, że film ma jeden tag albo jedno słowo.
- „Zaznacz wszystko” obok wyszukanych tagów, wytwórni i słów. Przy słowach zaznacza cały początek („ham…”), więc obejmuje też filmy wczytane później.
- „Wczytaj opisy pozostałych filmów” w tym samym oknie otwiera strony filmów, których opisu jeszcze nie znamy.
- Z opisu filmu zapamiętywane jest do 1500 znaków zamiast 500.

# 0.9.79 (versionCode 88)

- Szukaj wideo, szybsze tagi: strony filmów jednego serwisu są czytane po 2–4 naraz zamiast po jednej z przerwą. Gdy serwer zwalnia lub zgłasza błąd, wyszukiwarka sama wraca do wolnego tempa, a film, którego strona się nie otworzyła, dostaje drugą próbę.
- Strony na WordPressie: dane do 40 filmów przychodzą jednym zapytaniem. Gdy strona go nie obsługuje, filmy są otwierane tak jak dotąd.
- Aktorka z tagiem: strona dostaje też zapytanie „aktorka tag”, a filmy z tej odpowiedzi są sprawdzane najpierw. Film nie jest otwierany, gdy strona i tak nie podaje tego, czego mu brakuje.
- Aktorka z jednym imieniem: jej dział na stronie potwierdza filmy, jeśli nazywa się dokładnie tak samo i większość tytułów ją wymienia. Samo imię w tytule nadal niczego nie potwierdza.
- Tag pasuje także wtedy, gdy na stronie ma dłuższą nazwę, inną liczbę albo inny zapis w adresie.
- Strona, która trzyma tagi w kategoriach, jest pamiętana, więc następne szukanie nie zaczyna od błędnego adresu.
- Filmy podsunięte pod napisem „nic nie znaleziono” trafiają na listę tylko z własnym dowodem.
- Dokładny test strony: nazwa w tytule innego filmu nie jest już brana za tekst przy filmie, a log podaje czas pobierania stron filmów.

# 0.9.78 (versionCode 87)

- Szukaj wideo: po wejściu na stronę nad wynikami wyszukiwarka od razu wczytuje dane (tagi, aktorki, wytwórnie) wszystkich znalezionych na niej filmów, bez limitu. Przy „Wszystkich” stronach nadal sama wczytuje część filmów z każdej, a resztę daje przycisk „Wczytaj pozostałe filmy”, też bez limitu.
- W trakcie widać kręcące się kółko i „Wczytane 18 z 215”, a „×” obok przerywa. To, co już wczytano, zostaje na liście.

# 0.9.77 (versionCode 86)

- Szukaj wideo, strony na WordPressie: filmy o różnych kategoriach i tagach to znów jedna lista. Wcześniej część trafiała na „boczną”, a niepewne z niej znikały, przez co aktorka z tagiem potrafiła nie dać żadnego filmu.
- Reklamy z obcej domeny nie są już brane za listę filmów, gdy jest ich na stronie więcej (np. w dziale aktorki).
- Działy: gdy zapamiętany adres nie działa (np. tag jest na tej stronie kategorią), wyszukiwarka szuka prawdziwego w spisie strony, na stronach filmów i po nazwie linku. Adresy działów z przeczytanych stron filmów są zapamiętywane i znikają razem z historią wyszukiwania.
- Strony, które podają tagi tylko przy filmie: po szukaniu wyszukiwarka sprawdza do 25 filmów zamiast 6 (najwyżej 60 łącznie). Tag wpisany przy aktorce sprawdza też dalsze filmy, tak jak tag wybrany z listy.
- Wytwórnia znaleziona w dziale aktorek nie zmienia już adresu działów dla innych wytwórni.
- Dokładny test strony: liczy filmy potwierdzone przez dział, a log ma wnioski na początku i jest krótszy, więc mieści się przy wklejaniu.
- Log ukrywa też nazwy z kilku słów zakodowane w adresie więcej niż raz.

# 0.9.76 (versionCode 85)

- Szukaj wideo, dane filmu: linki ze stopki, nagłówka i menu strony nie są już brane za aktorki i tagi filmu. Szukana aktorka, która jest w tytule i na stronie filmu, nie znika razem z menu. Strony filmów zapamiętane z długimi listami ze stopki są odczytywane od nowa.
- Szukaj wideo, działy: działają też adresy z numerem przy nazwie (np. `/model/nazwa-123`). Adres jest brany z linku na stronie, a znaleziony dział jest pamiętany do zamknięcia aplikacji.
- Gdy na stronie wyników nie ma linku do działu, wyszukiwarka szuka go na stronach najwyżej dwóch filmów z nazwą w tytule, a potem w spisie aktorek, tagów lub wytwórni.
- Aktorka znana z jednego imienia jest potwierdzana działem albo stroną filmu.
- Dokładny test strony: aktorkę z tagiem sprawdza na podanym filmie i do ośmiu filmów łącznie, tą samą drogą co zwykłe szukanie, i mówi wprost, gdy żaden z nich nie ma tego tagu.

# 0.9.75 (versionCode 84)

- Szukaj wideo, tagi: po wybraniu kilku tagów lista pokazuje filmy, które mają choć jeden z nich. Wcześniej film musiał mieć wszystkie naraz. Tak samo działają tagi dopisane w polu do aktorki lub wytwórni.
- Pod tytułem filmu widać, które z wybranych tagów ma, a przy wybranym tagu liczbę jego filmów. Pozostałe tagi nie znikają po wybraniu pierwszego.
- Po wybraniu tagu wyszukiwarka sama sprawdza tagi dalszych filmów, najwyżej 20 z jednej strony i 100 łącznie (gdy włączone jest „Sprawdzaj dane filmów”).
- Przy sortowaniu według trafności filmy z największą liczbą wybranych tagów są na górze.
- Małe „×” obok tagu ukrywa filmy, które go mają. Wykluczony tag jest przekreślony, a dotknięcie cofa wykluczenie.
- Wybrane i wykluczone tagi są zapamiętywane dla szukanej aktorki i wracają przy następnym szukaniu. Znikają razem z historią wyszukiwania.
- Ustawienia wyszukiwarki, lista stron: nowa ikona „Dokładny test strony”. Dla podanej aktorki i tagu pokazuje, gdzie wyszukiwarka je gubi (lista wyników, dział, strona filmu, odczyt), i zbiera log z budową strony, bez adresów i nazwisk. Nie zmienia ustawień strony.

# 0.9.74 (versionCode 83)

- Szukaj wideo, zaznaczanie: przytrzymanie filmu zaznacza go, a kolejne dotknięcia dokładają następne. Zaznaczone filmy można otworzyć w obecnej, nowej albo innej grupie kart. Otwierają się w tle, a wyszukiwarka zostaje na ekranie. Nowa grupa dostaje nazwę od szukanego tekstu.
- Szukaj wideo, jeden film: dotknięcie pokazuje menu z przejściem do filmu, otwarciem w obecnej, nowej lub innej grupie, wysłaniem do MPV i kopiowaniem adresu.
- Szukaj wideo, scalone pozycje: dotknięcie i zaznaczenie dotyczą pierwszego filmu z grupy, a pozostałe strony rozwija strzałka po prawej.
- Szukaj wideo, powrót: po obejrzeniu filmu lista wraca w to samo miejsce, z tymi samymi wynikami, filtrami i rozwinięciami. Szukanie przerwane otwarciem filmu jest dokańczane.

# 0.9.73 (versionCode 82)

- Pływający guzik odtwarzania jest małym kółkiem z licznikiem filmów. Dotknięcie odtwarza film, przytrzymanie rozwija listę multimediów i zakładkę, a przytrzymanie i przeciągnięcie przesuwa guzik. Menu zamyka dotknięcie obok albo „Wstecz”. Kółko oznaczonej strony ma obwódkę w kolorze znacznika.

# 0.9.72 (versionCode 81)

- Wykrywanie filmów: zwykłe pliki wideo pobierane przez stronę (np. MP4) znów trafiają na listę multimediów. Od 0.9.65 były brane za nieczytelną listę DASH i pomijane, chyba że ich adres był w kodzie strony.
- Szukaj wideo, tryb „Wszystko”: film pasuje także wtedy, gdy szukana wytwórnia, osoba albo tag jest w danych strony, a nie w tytule.
- Scalanie: dwa filmy z różnych stron, które łączy samo nazwisko, zostają osobno, gdy ich długość różni się o więcej niż sekundę.
- Strona bez dalszych wyników szybciej kończy sprawdzanie przewijania.
- Logi: czytelne nazwy zamkniętych procesów, bez „0 MB”, i informacja, że pamięci procesów stron silnik nie podaje.

# 0.9.71 (versionCode 80)

- Przewijanie stron: aplikacja nie wysyła już wiadomości ze strony przy każdej klatce, a jej odpowiedzi mają format, który silnik przyjmuje. Wcześniej każde takie wywołanie kończyło się błędem. Strony dostają też prawdziwy stan zgody na powiadomienia zamiast zawsze „nie zapytano”.
- Szukaj wideo: strona, która zwykle pokazuje link „Dalej”, a teraz go nie ma, kończy szukanie od razu, bez ukrytej karty (po pierwszym szukaniu, w którym link zadziałał).
- Scalanie: dwa filmy z tej samej strony o różnych tytułach zostają osobno, nawet gdy mają tę samą długość i wspólną osobę lub wytwórnię. Pospolite słowa i sama nazwa wytwórni nie łączą już różnych filmów.
- Miniatury: gdy strona podaje obok obrazka krótki film, brany jest obrazek, a gdy ma tylko film, pokazuje się jego klatka.
- Log wyszukiwarki zawsze opisuje jedno szukanie i ukrywa jego zapytanie, także gdy w czasie kopiowania ruszy następne. Przy tysiącach wyników powstaje dużo szybciej.
- Listy DASH ze znakami przed początkiem albo z „&” w adresie są odczytywane. Przy innym błędzie log „Logi” podaje jego miejsce i czy lista była cała.
- Logi: postój między ruchami palca nie jest liczony jako zacięcie, a wcześniejsze raporty awarii mają podany rodzaj i przyczynę.

# 0.9.70 (versionCode 79)

- Szukaj wideo, miniatury: te na ekranie pobierają się pierwsze i nie czekają już za setkami miniatur pobieranych do scalania. Kilkanaście następnych na liście pobiera się na zapas. Każda miniatura pobiera się raz i zostaje w telefonie (do 60 MB, najwyżej 14 dni od ostatniego użycia), więc przy przewijaniu i kolejnym szukaniu jest od razu. Wyczyszczenie historii wyszukiwania usuwa też miniatury.
- Do scalania porównywane są tylko miniatury filmów, które mogą się połączyć, i dopiero po zakończeniu szukania.
- Lżejsze dane ze stron: pobrany kod traci skrypty, style i komentarze przed odczytem, a strony filmów są pobierane po dwie naraz, najwyżej 700 kB każda, po miniaturach i tylko przy widocznym ekranie wyszukiwarki.
- Po szukaniu aplikacja sama czyta do 30 stron filmów (wcześniej 100), najwyżej 6 z jednej strony, zaczynając od niepewnych. Resztę tagów pobiera przycisk nad listą.
- Lista odświeża się rzadziej podczas szukania, a liczenie tagów, porównywanie tytułów i odczyt odpowiedzi stron mniej obciążają telefon.
- Szybszy koniec szukania: gdy kolejna strona wyników ma już tylko znane filmy, aplikacja nie otwiera ukrytej karty i nie szuka przycisku ani przewijania. Zapamiętuje też na 30 dni strony, które pokazują wszystko od razu. Strona z jednym lub dwoma pasującymi filmami nie wymaga już karty.
- Wytwórnia jest rozpoznawana także na końcu tytułu („Osoba – Tytuł – Wytwórnia”), po przecinku i przed „presents”, więc takie filmy nie trafiają do niepotwierdzonych.
- Scalanie nie łączy już różnych filmów tej samej osoby tylko dlatego, że mają podobną długość.

# 0.9.69 (versionCode 78)

- Szukaj wideo, wybór strony: dotknięcie strony pokazuje tylko ją, a ponowne dotknięcie wszystkie. „Wszystkie” jest zawsze widoczne z lewej. Przytrzymanie dokłada lub zdejmuje stronę, gdy ma być kilka. W menu filmu jest „Pokaż tylko tę stronę”.
- Nowy rodzaj filtra „Wytwórnia” (fioletowy), obok aktorki, tytułu i tagu. Można go łączyć z pozostałymi, a przy kilku wytwórniach wystarczy dowolna. Nad wynikami są też wytwórnie znalezionych filmów, które zawężają listę bez nowego szukania.
- Po szukaniu aplikacja czyta ze stron filmów tagi, aktorki, wytwórnię, opis i długość za jednym otwarciem. Dzięki temu potwierdza więcej filmów; nazwa znaleziona tylko w opisie ma dopisek „w opisie”. Wytwórnię i początek opisu widać w menu filmu.
- „Sprawdź stronę” ma kroki „Opisy” i „Wytwórnie”, porównuje trzy filmy, żeby nie mylić menu strony z danymi filmu, i zapamiętuje, co strona podaje. W „Wskaż na stronie” można wskazać wytwórnię i opis.

# 0.9.68 (versionCode 77)

- Menu: w miejscu „Test znaczników” jest „Logi”. „Zacznij zapis” zapisuje do pliku zacięcia, ukryte błędy, awarie, wczytywanie stron, płynność, sieć, filmy, pamięć i temperaturę; pasek na ekranie ma guziki „Zacięło się” i „Zakończ”. Stary test znaczników jest w tym samym oknie.
- Gotowy log trafia do Pobranych i można go udostępnić. Nie ma w nim adresów, tytułów ani ciasteczek, a bez włączonego zapisu nic nie jest mierzone.

# 0.9.67 (versionCode 76)

- Ukrywanie pasków podczas przewijania: strona nie szarpie i nie cofa się, gdy górny pasek się chowa.
- Po krótkim przewinięciu z samej góry strony pasek zostaje schowany, zamiast wracać i ściągać stronę z powrotem.

# 0.9.66 (versionCode 75)

- Okno pobierania: przy plikach wideo jest przycisk „Odtwórz”, który otwiera film w MpvG (lub innym wybranym odtwarzaczu) bez zapisywania go w telefonie. Przydaje się na stronach, które szyfrują film w odtwarzaczu, ale mają własny przycisk pobierania.

# 0.9.65 (versionCode 74)

- Wykrywanie filmów: listy HLS i DASH są czytane z odpowiedzi, którą dostaje strona. Działa to też dla linków jednorazowych, list pobieranych przez POST i list podanych jako zwykły tekst lub obrazek.
- „Odtwórz przez BrowserG”: gdy serwer nie wyda listy drugi raz, używana jest ta ze strony, a do kawałków filmu dopisywane są brakujące parametry strony.
- Filmy z DRM mają oznaczenie na liście multimediów i nie są wysyłane do MpvG.

# 0.9.64 (versionCode 73)

- Play pomija kilkusekundowe podglądy. Gdy strona nie daje adresu filmu, a film jest na ekranie, otwiera go w odtwarzaczu BrowserG.
- MpvG zaczyna film od miejsca, do którego doszedł na stronie (wymaga MpvG 0.54).
- „Odtwórz przez BrowserG” w menu filmu na liście multimediów: MpvG dostaje film pobierany przez przeglądarkę, gdy serwer nie wpuszcza odtwarzacza. Działa dla HLS i zwykłych plików, bez zapisywania filmu.
- Lista multimediów pokazuje też filmy HLS, których listę serwer wydaje tylko stronie; Play otwiera je przez BrowserG.

# 0.9.63 (versionCode 72)

- Pełny ekran: film zajmuje całą szerokość ekranu, bez szarego pasa przy aparacie. Przyciski i HUD omijają otwór aparatu.

# 0.9.62 (versionCode 71)

- Odtwarzacz: HUD w rogach jak w MpvG: godzina, bateria, prędkość filmu, pobieranie całej przeglądarki i czas do końca. Róg i rozmiar każdej pozycji można zmienić albo ją ukryć.
- Odtwarzacz: cienki mini pasek postępu na dole, gdy sterowanie jest schowane. Grubość i kolor do wyboru.
- Odtwarzacz: trzy guziki z lewej można przeciągnąć w dowolne miejsce oraz zmienić ich rozmiar i widoczność (ikona z czterema strzałkami na dole). Układ zapamiętuje się osobno dla ekranu poziomego i pionowego.
- Odtwarzacz: ambient jak w MpvG. Przycisk na dole wypełnia czarne pasy kolorami z krawędzi filmu; film zostaje bez zmian. Wybór jest zapamiętywany.
- Odtwarzacz: część „już wczytana” po przewinięciu nie obejmuje odcinków, których nie pobrano.

# 0.9.61 (versionCode 70)

- Odtwarzacz: nowe ustawienie „Guziki z lewej zawsze widoczne”. Prędkość, cofanie i przewijanie zostają na filmie, gdy reszta sterowania znika.

# 0.9.60 (versionCode 69)

- Odtwarzacz: gesty jak w MpvG. Podwójne dotknięcie środka zatrzymuje i wznawia film, a kolejne szybkie dotknięcia z boku sumują przewijanie.
- Odtwarzacz: przy przytrzymaniu (2×) przesunięcie palca w bok zmienia prędkość.
- Odtwarzacz: przewijanie palcem zależy od tempa. Wolny ruch przewija dokładnie, szybki do 5 minut na szerokość ekranu.
- Odtwarzacz: trzy przyciski z MpvG po lewej stronie: prędkość (1,5× lub 1×), cofanie i przewijanie do przodu o 10 s. Przytrzymanie albo przesunięcie pokazuje więcej opcji: 1–2× oraz 30, 60 i 90 s. Każdy można ukryć w ustawieniach.
- Odtwarzacz: usunięto przycisk blokady ekranu.

# 0.9.59 (versionCode 68)

- Odtwarzacz: nowy przycisk „MpvG (test)” na pasku przy filmie. Film dalej odtwarza strona, a MpvG pokazuje jego obraz i daje pauzę, przewijanie i prędkość. Przydaje się tam, gdzie strona nie podaje adresu filmu. Wymaga MpvG 0.53. To prototyp, bez gestów.

# 0.9.58 (versionCode 67)

- Szukaj wideo: po szukaniu aplikacja sprawdza tagi znalezionych filmów i je zapamiętuje. Gdy lista wyników ich nie podaje, otwiera strony filmów, bez obrazków, najwyżej 20 z jednej strony i 100 łącznie. Więcej sprawdza na życzenie, a w ustawieniach można to wyłączyć.
- Szukaj wideo: nad wynikami są tagi znalezionych filmów z liczbą pozycji. Dotknięcie zostawia na liście tylko pasujące filmy, bez ponownego szukania. Można wybrać kilka tagów; liczą się też podobne zapisy, dłuższe tagi z tym słowem i słowa w tytule.
- Szukaj wideo: „+” i „Tag” podpowiada najpierw tagi znalezionych filmów. Przy szukaniu we wszystkim wpisany tekst zostaje, a tag można do niego dołożyć.
- Szukaj wideo: filmy bez znanych tagów są przy zawężaniu w zwijanej sekcji.

# 0.9.57 (versionCode 66)

- Szukaj wideo: nowe wpisywanie filtrów. Nad polem wybierasz „Aktorka”, „Tytuł” albo „Tag”, a to, co piszesz, dostaje ten rodzaj i kolor. Aplikacja już nie zgaduje, co jest czym.
- Szukaj wideo: gotowe nazwy są w polu kolorowymi etykietami. „×” usuwa etykietę, a dotknięcie nazwy pozwala zmienić rodzaj albo poprawić tekst. Etykieta powstaje po wybraniu innego rodzaju, podpowiedzi, przecinku albo wyszukaniu.
- Szukaj wideo: podpowiedzi są listą pod polem i dotyczą tylko wybranego rodzaju. W pustym polu pokazują nazwy z ostatnich szukań.
- Szukaj wideo: po wyszukaniu zostają same etykiety. „+” dokłada następne, a usunięcie lub zmiana etykiety od razu szuka od nowa. „Wstecz” podczas wpisywania wraca do wyników.
- Szukaj wideo: szukanie we wszystkim włącza się ponownym dotknięciem wybranego rodzaju, gdy w polu nie ma etykiet.

# 0.9.56 (versionCode 65)

- Szukaj wideo: filtry „Aktorka”, „Tytuł” i „Tagi” można włączyć razem, a wszystko wpisuje się w jedno pole. Na głównej liście są tylko filmy pasujące do wszystkich włączonych filtrów. „Wszystko” działa jak dotąd.
- Szukaj wideo: wpisany tekst ma kolory: aktorka zielony, słowa z tytułu czerwony, tagi niebieski, a wykluczone słowa są przekreślone. Te same kolory są w tytułach wyników i w historii.
- Szukaj wideo: pod polem widać rozpoznane fragmenty. Dotknięcie zmienia rodzaj, a aplikacja zapamiętuje poprawkę.
- Szukaj wideo: aplikacja rozpoznaje i podpowiada nazwiska oraz tagi z historii, z opisów znalezionych filmów i ze spisów odczytanych przez „Sprawdź stronę”. Lista zostaje w telefonie i znika przy czyszczeniu historii.
- Szukaj wideo: przy aktorce i słowach z tytułu strony dostają też drugie zapytanie, z nazwiskiem i słowami razem.
- Szukaj wideo: filmy, w których tytule brakuje szukanych słów, są w zwijanej sekcji „Bez szukanych słów”, zamiast znikać. Przy szukaniu aktorki słowo podane tylko jako tag już nie wystarcza; do tego służy filtr tagów.

# 0.9.55 (versionCode 64)

- Szukaj wideo: „Sprawdź stronę” w ustawieniach stron. Aplikacja sama przechodzi przez stronę i pokazuje, co działa: wejście, wyszukiwarka, filmy z miniaturami i długościami, kolejne strony, strona filmu, aktorki, tagi i szybkie pobieranie. Słowa do prób bierze z tytułów na stronie, można też wpisać własne.
- Szukaj wideo: przy sprawdzaniu aplikacja uczy się adresów działów aktorek i tagów ze spisów na stronie i sprawdza je na innym nazwisku. Zapisuje tylko to, co zadziałało; „Cofnij zmiany” przywraca poprzednie ustawienia. Adresów wpisanych ręcznie nie zmienia, a lepszy adres wyszukiwania tylko proponuje.
- Szukaj wideo: stronę można dodać samym adresem, np. strona.pl. Aplikacja znajduje jej wyszukiwarkę.
- Szukaj wideo: „Sprawdź wszystkie” sprawdza strony po kolei, a przy każdej zostaje krótki wynik. Gdy strona dwa razy z rzędu działa gorzej niż przy sprawdzeniu, aplikacja proponuje ponowne sprawdzenie.
- Szukaj wideo: „Wskaż na stronie” pozwala dotknąć filmu, przycisku dalszych wyników, aktorki albo tagu, gdy aplikacja sama ich nie rozpoznaje.
- Szukaj wideo: filmy, których tytuł jest osobnym linkiem obok miniatury, nie są już pomijane.

# 0.9.54 (versionCode 63)

- Szukaj wideo: filmy pokazują się, gdy tylko lista na stronie jest gotowa, bez czekania na reklamy i ramki. Późniejszy odczyt dokłada brakujące filmy, miniatury i długości. Przełącznik „Szybsze pokazywanie wyników” w ustawieniach.
- Szukaj wideo: domyślnie 3 strony naraz zamiast 2 (własne ustawienie zostaje). Bez czekania na leniwe obrazki, gdy filmy mają już miniatury, i bez podwójnego pobierania strony użytej do sprawdzenia adresu.
- Szukaj wideo: wybór, czego szukasz: wszystko, aktorka, tytuł albo tagi. Przy aktorce liczy się całe imię i nazwisko, także pisane łącznie (Krzysztof Krawczyk i krzysztofkrawczyk) lub w odwrotnej kolejności. Można dodać słowa z filmu, #tag i -słowo oraz kilka nazwisk po przecinku. Filmy bez potwierdzenia i filmy z kimś innym są w osobnych, zwijanych sekcjach, a przy filmie widać, skąd wiadomo, że pasuje.
- Szukaj wideo: przy aktorce i tagach aplikacja korzysta też z ich działów na stronach i sama uczy się adresów działów. Adres można wpisać ręcznie przy stronie; przełącznik w ustawieniach.
- Szukaj wideo: strony, które dają te same filmy bez uruchamiania skryptów, są czytane bez ukrytej karty. Aplikacja porównuje obie drogi, a gdy szybka zawiedzie, wraca do karty. Przełącznik „Szybkie pobieranie” i „Zawsze otwieraj w ukrytej karcie” przy stronie.
- Szukaj wideo: kolejna strona wyników pobiera się razem z bieżącą, najwyżej dwa zapytania naraz do jednej strony. Najszybsze strony ruszają pierwsze, a połączenia otwierają się już w trakcie pisania.
- Szukaj wideo: powtórzone szukanie pokazuje zapamiętane wyniki od razu, a po 30 minutach odświeża je w tle. Przycisk „Odśwież” szuka od nowa. „Wyczyść wyszukiwanie” i czyszczenie historii usuwają też zapamiętane wyniki.
- Ukryte karty wyszukiwarki nie wczytują ramek z obcych stron, poza weryfikacją i logowaniem.
- Log wyszukiwarki: wiersz `time` z czasami każdej strony od dotknięcia „Szukaj” (kolejka, start karty, sieć, lista, pełne wczytanie, pierwszy wynik, koniec).

# 0.9.53 (versionCode 62)

- Szukaj wideo: filmy ze stron na WordPressie nie są już traktowane jak boczne polecane, więc trafność i sortowanie są poprawne. Linki do obcych domen są odsiewane także z głównej listy.
- Szukaj wideo: szybszy koniec, gdy strona nie ma dalszych wyników (bez klikania nieaktywnego „Następna”, krótsze czekanie po przewinięciu, rozpoznanie ostatniej strony WordPressa). Limit czasu działa też przy stronach „bez limitu”.
- Szukaj wideo: różne tytuły o tej samej długości łączą się tylko wtedy, gdy wspólne jest też słowo spoza zapytania.
- Log wyszukiwarki: ukrywa także ucięte zapytanie, podaje wersję aplikacji, prawdziwe czasy, połączone grupy i powody braku odcisków miniatur.

Ulepszenia wyszukiwarki:

- Miniatury, których strona nie chce wydać zwykłemu pobieraniu, wczytują się przez silnik przeglądarki.
- Porównywanie miniatur pomija czarne pasy i używa dwóch odcisków, więc lepiej łączy te same filmy, a zaślepki nic nie łączą.
- Zamiast samego „0 wyników” widać powód: brak wyników, blokada, pytanie o zgodę lub wiek, błąd strony albo nieznany układ. Przyciski „Ponów” i „Otwórz stronę”; po powrocie wyszukiwanie na tej stronie rusza jeszcze raz.
- Po blokadzie lub przeciążeniu strona dostaje przerwę (także według `Retry-After`); „Ponów” ją omija.
- Ukryte karty nie wczytują obrazków, fontów i filmów. Gdy strona gubi przez to miniatury, aplikacja sama to wykrywa. Przełącznik w ustawieniach.
- „Rozdziel grupę” działa na stałe, a pojedynczy film można wyjąć z grupy. Zapamiętane decyzje usuwa „Zapomnij rozdzielone grupy”.
- Filtry gotowej listy: długość od–do, tylko z podaną długością, bez słów, znalezione na co najmniej dwóch stronach. W polu wyszukiwania działa "dokładna fraza" i -słowo.
- Tytuły, miniatury i długości są uzupełniane z danych strukturalnych stron (JSON-LD, microdata). Przy scalaniu po nazwie i długości brakujące długości są sprawdzane na stronach najwyżej 15 filmów. Przełącznik w ustawieniach.
- Sortowanie według trafności uwzględnia miejsce filmu na stronach; można to wyłączyć przy wybranej stronie.
- „Zapisz stronę testową” w teście strony tworzy anonimowy plik do sprawdzania odczytu. Testy odczytu: `tests/video-search/`, uruchamiane przez `tools/check.sh`.

# 0.9.52 (versionCode 61)

- Zmiana bez wpływu na działanie aplikacji: dodane CLAUDE.md, opis kontraktu z MpvG i skrypt `tools/check.sh`, odświeżone README, HANDOFF i CHANGELOG.
- Build w GitHub Actions uruchamia testy jednostkowe przed złożeniem APK. APK jest przechowywane 14 dni, a nowszy build przerywa starszy na tej samej gałęzi.

# 0.9.51 (versionCode 60)

- Szukaj wideo: łączenie wpisów z tej samej strony przy tej samej długości, ignorowanie dopisanych numerów, formy słów (np. bro/brother) oraz różne tytuły tego samego filmu od stopnia „luźne”.

# 0.9.50 (versionCode 59)

- Szukaj wideo: powtórzone nagrania z tej samej strony wchodzą do grupy, 4 stopnie łączenia, limit wyników i stron wpisywany ręcznie lub bez limitu, szybsze scalanie.

# 0.9.49 (versionCode 58)

- Szukaj wideo: dokładniejsze scalanie wyników (wagi rzadkich słów, odmiana i sklejanie słów, długość, podobna miniatura).

# 0.9.46 – 0.9.48 (versionCode 55–57)

- Pasek stanu jest widoczny przy otwartej klawiaturze w całej aplikacji (poprawka białego pasa). Górny odstęp uwzględnia pasek stanu albo wycięcie aparatu na wszystkich ekranach.

# 0.9.42 – 0.9.45 (versionCode 51–54)

- Szukaj wideo: kolejne strony pobierane w tle, klikanie numerów stron, zapasowe sposoby stronicowania, odsiew reklam i rozpoznawanie końca wyników.
- „Testuj wszystkie strony” oraz nauczony sposób stronicowania z przyciskiem „Zapomnij”.

# 0.9.37 – 0.9.41 (versionCode 46–50)

- Szukaj wideo: doładowanie kolejnych stron wyników, zgadywanie adresu następnej strony, kompaktowy wygląd, strony jako filtr wyników, „Wyczyść wyszukiwanie”.
- Kopiowane logi wyszukiwarki nie zawierają domen, nazw stron ani zapytania.

# 0.9.35 – 0.9.36 (versionCode 44–45)

- Szukaj wideo: scalanie wyników z różnych stron, ponawianie strony, nowe sortowania, ustawienia scalania.

# 0.9.33 – 0.9.34 (versionCode 42–43)

- Nowa funkcja „Szukaj wideo”: akcja dolnego paska, wyszukiwanie na wybranych stronach, dopasowanie z tolerancją, osobne ustawienia.

# 0.9.31 – 0.9.32 (versionCode 40–41)

- Losowa kolejność działa na większej liczbie stron, także z własnym losowaniem. Wyjątki dla poszczególnych serwisów i lepsze mieszanie.

# 0.9.30 (versionCode 39)

- Okno oznaczania: kompaktowe kolory, tagi zawijane w liście, własna kolejność tagów.

# 0.9.28 – 0.9.29 (versionCode 37–38)

- Liczba kolorów znaczników do wyboru, od 2 do 12.

# 0.9.26 – 0.9.27 (versionCode 35–36)

- Losowa kolejność filmów na listach: przycisk, doładowanie stron, tasowanie, włącznik.

# 0.9.23 – 0.9.25 (versionCode 32–34)

- Wideo jest odtwarzane tylko w MPV (podgląd wideo Media3 wyłączony).
- Przekazanie do odtwarzacza znajduje MpvG, zawsze wysyła tytuł i pełniejszy opis strumienia, a ciasteczka obejmują także partycjonowane.

# 0.9.22 (versionCode 31)

- Okno oznaczania (z miniatury i z pływającego Play) ma pod kolorami wiersz tagów: dotknięcie zaznacza kilka tagów naraz, pole z ikoną + tworzy nowy tag i od razu go zaznacza. Wybrane tagi zapisują się razem ze znacznikiem.
- Ostatnio użyte tagi są domyślnie zaznaczone przy następnym oznaczeniu (można je odznaczyć).
- Zmiana koloru już oznaczonej strony nie pokazuje tagów (te zmieniasz na liście).

# 0.9.19 – 0.9.21 (versionCode 28–30)

- Mniejsze opóźnienie po powrocie do aplikacji: łagodniejsze usypianie kart, lżejsze wznawianie, odczyt historii poza głównym wątkiem.
- Ustawienia wydajności: sekcja kart w tle i pomiary.

# 0.9.18 (versionCode 27)

- Pełniejsze przekazanie strumienia do MpvG: cały Referer, nagłówki żądania, tytuł, adres po przekierowaniach, opis strumienia.

# 0.9.17 (versionCode 26)

- Lista znaczników pokazuje nazwę filmu zamiast surowego adresu (adres jest pod nazwą, a gdy nazwy nie ma, pokazuje się sam adres). Wyszukiwanie obejmuje też nazwy.
- Po oznaczeniu pojawia się okno „Nazwa filmu” z proponowaną nazwą: „Zatwierdź” zapisuje ją (można poprawić), „Zostaw propozycję” zostawia zapisaną. Z pływającego Play propozycją jest tytuł strony, z miniatury skrypt strony czyta nazwę z karty (title, aria-label, nagłówek, alt, tekst linku) jako osobne pole poza kluczem znacznika.
- Dopisek serwisu w tytule (np. „... - NazwaSerwisu”) jest odcinany automatycznie, gdy zawiera nazwę hosta. Gdy usuniesz taki dopisek ręcznie, aplikacja zapamiętuje go dla tego serwisu i odcina przy kolejnych oznaczeniach.
- Menu przytrzymania: „Zmień nazwę”. Baza profili w wersji 7 (kolumna `title`, migracja bez utraty danych), tytuły są w kopii zapasowej. Starsze znaczniki nie mają nazwy i pokazują adres.
- Wskazywanie tytułu palcem na stronie z zapamiętaniem miejsca dla serwisu jest planowane na kolejny etap.

# 0.9.16 (versionCode 25)

- Poprawka: okno wyboru koloru z przycisku „Oznacz tę stronę” (pływający Play) znikało po ułamku sekundy. Okno zabiera fokus oknu aktywności, a ekran główny ukrywa pływający przycisk bez fokusu, więc razem z przyciskiem znikał stan okna. Stan okna trzyma teraz aktywność, a przycisk zostaje na ekranie, gdy okno jest otwarte.

# 0.9.15 (versionCode 24)

- Workflow „Build signed APK”: plik i artefakt mają nazwę z wersją i skrótem commita, np. `BrowserG-v0.9.15-24-abc1234-arm64-v8a.apk`, więc kolejne buildy się nie nadpisują. Wersja jest czytana z `app/build.gradle.kts`. Kod aplikacji bez zmian.

# 0.9.14 (versionCode 23)

- Pływający przycisk Play / lista wykrytych wideo ma trzeci segment: zakładka „Oznacz tę stronę”. Pozwala oznaczyć kolorem (4 kolory, punkty jak na miniaturach) stronę, na której właśnie jesteś, albo zmienić kolor i usunąć znacznik. Ikona pokazuje kolor znacznika.
- Znacznik używa tego samego klucza co miniatura tej strony na liście (adres bez fragmentu #), więc po powrocie na listę miniatura jest już oznaczona, a film pojawia się w „Oznaczone filmy” z adresem. Przycisk jest ukryty w kartach prywatnych, przy wyłączonych znacznikach i na stronach, których nie da się oznaczyć (strona główna serwisu, wyniki wyszukiwania itp.).

# 0.9.13 (versionCode 22)

- Tagi mają kolor do wyboru z 8 odcieni (kropka przy tagu w „Zarządzaj tagami”); kolor widać na belkach i kafelkach. Baza profili w wersji 6 (kolumna `color` w tagach, migracja bez utraty danych); kolory tagów są też w kopii zapasowej.
- Sortowanie „Wg tagu”: filmy zgrupowane według pierwszego (alfabetycznie) tagu, bez tagów na końcu, w grupie od najnowszych.
- W „Zarządzaj tagami” przycisk „Otwórz wszystkie z tym tagiem w jednej grupie” (z całego profilu, niezależnie od filtrów).

# 0.9.12 (versionCode 21)

- Kopia zapasowa (kategoria Profile) obejmuje teraz znaczniki filmów (adres, kolor, data), listę tagów i przypisania tagów do filmów. Przywracanie zastępuje znaczniki i tagi tymi z kopii. Starsze kopie bez znaczników przywracają się jak dotąd i nie ruszają obecnych znaczników ani tagów. Kopie zawierają teraz adresy oznaczonych stron, więc warto je szyfrować.
- Poprawka buildu 0.9.11: konflikt sygnatur JVM w kontrolerze listy (`setSort`, `setViewGrid`).

# 0.9.11 (versionCode 20)

- Tagi: dowolnie wiele tagów na film; nowe okno „Zarządzaj tagami” (tworzenie, zmiana nazwy, usuwanie, liczba filmów przy tagu) w jednym miejscu.
- Filtrowanie po tagach jest już włączone: wybierasz kilka wcześniej utworzonych tagów naraz i widzisz tylko pasujące filmy. Tryb do wyboru: ze wszystkimi wybranymi tagami (domyślnie) albo z którymkolwiek. Szukanie po tekście obejmuje też nazwy tagów.
- Prawy panel boczny (od zakładek) ma na górze przełącznik „Zakładki / Znaczniki”. Zakładka „Znaczniki” to ta sama lista co w ustawieniach (wspólny kod): belki, siatka/lista, sortowanie, filtry kolorów i tagów, wyszukiwanie, menu przytrzymania. Film z panelu otwiera się w nowej karcie. W kartach prywatnych znaczniki są niedostępne.
- Usunięty pref `marked_videos_tag_filter_enabled` (filtr tagów działa zawsze).

# 0.9.10 (versionCode 19)

Lista oznaczonych filmów (etapy 1 i 2).
- Widok listy lub siatki (przełącznik w pasku), pasek filtrów po 4 kolorach z liczbą filmów, wyszukiwanie po adresie i tagach, „Zaznacz wszystko” w trybie zaznaczania, stan pusty z podpowiedzią.

- Ustawienia → Znaczniki filmów → „Oznaczone filmy”: lista wszystkich oznaczonych filmów bieżącego profilu. Każdy film ma osobną cienką belkę: pasek w kolorze znacznika, adres strony, punkty (kolor 1 = 4 pkt, 2 = 3, 3 = 2, 4 = 1) i tagi.
- Sortowanie: domyślnie wg daty dodania od najnowszych, do wyboru od najstarszych, wg koloru (własna kolejność kolorów: który na górze, 2., 3., 4.) i wg punktów (przy remisie wyżej nowszy). Wybór zakresu: wszystkie strony albo jedna strona (z liczbą filmów i sumą punktów).
- Przytrzymanie belki: zaznacz, otwórz, otwórz zaznaczone w jednej grupie kart, zmień kolor, dodaj tag, wyślij do MPV (adres zwykłej strony z filmem), kopiuj adres, usuń znacznik. Zaznaczone filmy mają też pasek akcji masowych.
- Tagi: tworzysz je sam (pole i ikona +), tag jest globalny i dostępny przy wszystkich filmach, film może mieć kilka tagów. Przygotowane (domyślnie wyłączone ustawieniem `marked_videos_tag_filter_enabled`): filtrowanie listy po wybranych tagach.
- Baza profili w wersji 5: kolumna `url` w znacznikach oraz tabele `marker_tags` i `marker_tag_links` (migracja bez utraty znaczników). Znaczniki oznaczone wcześniej nie mają zapisanego adresu i pokazują się jako „Adres nieznany”; adres zapisuje się przy nowym oznaczeniu. Kopia zapasowa nadal nie zawiera znaczników ani tagów.

# 0.9.9 (versionCode 18)

- Znaczniki filmów: po wybraniu „Oznacz film” pojawia się zwarte okienko z wyborem jednego z 4 kolorów poświaty (domyślnie zielony, czerwony, pomarańczowy, niebieski). Znacznik zapamiętuje numer koloru, który wraca po restarcie.
- Ustawienia → Znaczniki filmów: suwak grubości ramki (2–8 px) z podglądem na żywo oraz ikona palety przy każdym z 4 kolorów (gotowe odcienie, suwaki odcienia i jasności, „Domyślny”). Zmiana odcienia przekolorowuje też wcześniej oznaczone filmy tego koloru. Nowe ustawienia działają po ponownym otwarciu strony.
- Baza profili w wersji 4: istniejące znaczniki zostają zielone (migracja domyślna), logika wykrywania i przekazywania do MPV bez zmian.

# 0.9.8 (versionCode 17)

- Wydajność przy wielu kartach: karta otwarta w tle (z linku lub rozszerzenia) nie ładuje się, dopóki na nią nie wejdziesz; do tego czasu ma tylko adres. Wyłącza to ustawienie `defer_background_tab_load`.
- Karty w tle są usypiane po 10 minutach bezczynności (nie dotyczy aktywnej, przypiętych, z odtwarzaniem i incognito). Ustawienia `idle_hibernate_minutes` (0 = wyłączone) i `max_live_background_tabs` (0 = automatycznie wg RAM). Karty jeszcze nieodwiedzone nie liczą się do żywych sesji.
- Zapis kart: seria szybkich zapisów łączy się w jeden, baza nie jest przepisywana bez zmian, a historia karty nie jest serializowana ponownie, gdy się nie zmieniła.
- Miniatury kart: mniejszy cache w pamięci, czyszczony przy braku pamięci.
- Logi pomiarowe pod tagiem `BrowserGPerf`.

# 0.9.7 (versionCode 16)

- Historia Wstecz/Dalej każdej zwykłej karty jest zapisywana na dysku i przywracana po zabiciu procesu aplikacji (dotyczy kart, które zostały wcześniej załadowane; incognito nigdy).
- Odtwarzacze podglądu (wideo i audio) przejmują fokus audio i pauzują po odłączeniu słuchawek.
- README i CHANGELOG opisują BrowserG.

# 0.9.6 (versionCode 15)

- Znaczniki: długie przytrzymanie tytułu karty strukturalnej oferuje „Oznacz". Karty z dodatkowymi linkami i dokładnie jednym obrazkiem są rozpoznawane (klucze bez zmian). Trafienie przeżywa mutacje warstw podglądu, a pytanie o trafienie jest ponawiane raz.
- TestLab: zdarzenia PRESS_TRACE z przebiegiem dotknięcia.

# 0.9.5 (versionCode 14)

- Znaczniki: trafienie strukturalne w dowolnym miejscu linku karty, zdarzenie MENU_DECISION w TestLab.

# 0.9.4 (versionCode 13)

- Stabilność: blokada na silniku blokera witryn (use-after-free), obsługa nieobsłużonych wyjątków, limit i kontrola pobierania list.
- Kopia zapasowa: przywracanie przez etap pending_restore stosowany przy starcie, limity nagłówka Argon2, grupy kart w kopii, import zakładek HTML z unescape, `allowBackup=false`.
- Karty: bramka gestu dla wyskakujących okien, foldery zachowane po wyłączeniu funkcji, historia zamkniętych kart po Wstecz, `configChanges`.
- Play/MPV: fallback do wydania MPV i wybór aplikacji, poprawki wyboru audio, opcjonalne ciasteczka tej samej witryny.
- Znaczniki: klucz YouTube tylko z `v`, ponawianie po zajętej stronie.

# 0.9.2 – 0.9.3

- Podbicia wersji (0.9.2 → 11, 0.9.3 → 12).

# 0.9.1 – 0.5

Patrz [HANDOFF.md](HANDOFF.md), sekcja „Co zostało zrobione i dlaczego": V0.1 (nazwa, applicationId, nawigacja), V0.3 (MPV Alpha, szuflady), V0.5 (znaczniki i TestLab), V0.6 (polski interfejs), V0.7 (foldery kart), V0.8 (edytor menu linków), V0.9–0.9.1 (dolny pasek, dwustrefowy Play).

---

# Historia ClintGecko

Poniżej niezmieniony changelog upstreamu ClintGecko (baza 1.0.6-r2). Dotyczy projektu jhaiian/ClintGecko.

# v1.0.6-r2

This is a small emergency update for v1.0.6. It fixes a few problems you reported right after the release. Thank you all for the quick reports!

---

## Improvements

- The link, image, and link preview menus now show **Open in normal tab** instead of **Open in incognito** when you're already in an Incognito tab, so you can move a link out of Incognito in one tap.
(Thanks to @anonymous-shanks for suggesting this [#93](https://github.com/jhaiian/ClintGecko/issues/93))
- New **Open in new tab in group** in the link menu. It opens the link in the background and puts it in a group with the tab you're on. It shows up when tab groups are turned on.
(Thanks to @anonymous-shanks for suggesting this [#93](https://github.com/jhaiian/ClintGecko/issues/93))

---

## Bug Fixes

- Fixed Clint crashing when a download started on some Android 16 phones. Those phones only have part of the Live Updates support, so Clint now checks for it first and uses a normal download notification when it's missing. The **Live updates** setting is hidden on those phones too.
(Thanks to @cabinz3q for reporting this [#91](https://github.com/jhaiian/ClintGecko/issues/91))
- Fixed pop-ups taking a long time to open, or not opening at all, when a content blocker like uBlock Origin handles them. They now open right away.
(Thanks to @anonymous-shanks for reporting this [#79](https://github.com/jhaiian/ClintGecko/issues/79))

---

# v1.0.6

## Announcement

Today, November 24, 2026, marks the anniversary of the premiere of Hawkeye, my favorite show of all time. To celebrate, I'm introducing all of you to:

- **[Kate](https://github.com/jhaiian/Kate)** – An open-source local music player with synced lyrics and customizable themes.
- **[Lucky](https://github.com/jhaiian/Lucky)** – An Android video player built with Rust, featuring motion interpolation.

I engineered both of them, and both support Clint themes!

Lucky is still in early development, but frick it, I'm releasing it today as well.

As for Clint, read the full changelog below!

---

## What's New

### Video Player

Clint now has its own video player! It works with videos on almost any website.

- Tap a website's fullscreen button and the video opens in Clint's player instead. If you'd rather use the site's own player, turn off **Use for website fullscreen**.
- A small floating bar shows up over videos with **Pop-up player**, **Fullscreen**, and a close button. You can use it to open any video in Clint's player, even when the site's fullscreen button doesn't work.
- The player has a seek bar, play and pause, skip back and forward, playback speed from 0.25x to 3x, screen fit (Fit, Stretch, Zoom, Original, 16:9, and 4:3), lock controls, rotate screen, pop-up player, and play in background. Live streams show a **LIVE** badge.
- Swipe the left side to change the brightness, the right side to change the volume, or across the screen to seek.
- Double-tap the left or right side to skip back or forward, and press and hold to play at 2x until you let go.
- If Media Capture found other qualities or audio tracks for the video, you can switch between them right from the player. Subtitles that come with the video can be turned on and off too.
- Clint remembers the screen fit you picked.
- The screen stays on while a video is playing.
- **Auto picture-in-picture** keeps a fullscreen video playing in a small window when you leave the app. The window has skip back, play and pause, and skip forward buttons, and the video fills the whole window.
- Switching to another tab closes the player.
- The Media Capture video preview and the new **Play** button in the download dialog use the same player.

#### Video Player Settings

Everything is in the new **Video player** page in Settings › Browser.

- Turn the player, **Use for website fullscreen**, **Floating video button**, and **Auto picture-in-picture** on or off.
- Turn **Swipe gestures**, **Double-tap to skip**, and **Hold to speed up** on or off.
- **Remember brightness and volume** brings back the levels you last set with swipe gestures when a video opens. It's off by default.
- **Skip interval** can be 5, 10, or 30 seconds.
- **Player buttons** lets you choose which buttons show in the player.
- **Progress bar style** has Slider, Thin line, Thick bar, Squiggle, and Dots.
- **Hide controls after** 2, 4, 6, or 10 seconds.
- **Theme-colored icons** tints the player icons with your accent color instead of white.

(Thanks to @Woallin, @xmiseggs, @meishah, and @gigisforza70 for suggesting this [#14](https://github.com/jhaiian/ClintGecko/issues/14) [#38](https://github.com/jhaiian/ClintGecko/issues/38) [#85](https://github.com/jhaiian/ClintGecko/issues/85) [#72](https://github.com/jhaiian/ClintBrowser/issues/72))

---

### Profiles

Profiles are now fully separate from each other. Each one has its own tabs, cookies, site data, bookmarks, history, downloads, site permissions, and extensions, so you can keep things like Work and Personal apart.

- Tap a profile to switch to it, or use **Switch profile** in the browser menu or the tab manager's ⋮ menu.
- Tabs from every profile stay in your tab manager. Opening a tab from another profile switches you to that profile.
- Each profile can have its own extensions turned on.
- New **Temporary profile** option. Its tabs, data, and bookmarks are erased when its last tab closes or when you close the app.
- New **Profile switcher** button for the address bar. Tap it to pick a profile, or long press it to switch to the next one. It's hidden by default, so turn it on in Customize Toolbar if you want it.
- Each profile can also have its own homepage and favorites.
- Deleting a profile now also deletes its bookmarks, history, and site permissions. Its downloads move to the Default profile.

(Thanks to @Subbarao6338 for suggesting this [#71](https://github.com/jhaiian/ClintGecko/issues/71))

---

### A New Browser Menu

The browser menu got a full redesign.

- Items are now grouped into **Quick actions** (a grid of icon tiles), **Toggles** (on and off chips), and a **List** of full-width rows.
- A page header at the top shows the site name and whether the connection is secure.
- A navigation bar with Back, Forward, Reload, Bookmark, and Share. You can swap any of them for Home or New tab, or hide the bar completely.
- New **Create Favorite** item. It opens the Add site dialog with the current page already filled in.
- New **Find in page** item.
- The extensions list in the menu can now be sorted by **Enabled first**, **Name (A–Z)**, **Recently used**, or **Custom order**. You set the custom order by dragging.
- A **Customize** shortcut at the bottom of the menu.

#### Customize Menu

- Drag items between sections, or tap the section button on an item to move it. Items in **Hidden** won't show up in the menu.
- New **Grid columns** (3, 4, or 5), **Density** (Comfortable or Compact), **Page header**, **Labels under icons**, and **Show navigation bar** options.
- Tap a navigation bar button to swap it for another one.
- A live preview of your menu at the top. Tap the arrows to see it fullscreen.
- Your old order and hidden items carry over.

(Thanks to @Subbarao6338 and @super585 for suggesting this [#69](https://github.com/jhaiian/ClintGecko/issues/69) [#81](https://github.com/jhaiian/ClintBrowser/issues/81))

---

### Customize Toolbar

New **Customize Toolbar** page in Settings › Look and feel.

- Reorder the buttons next to the address bar, or turn off the ones you don't use. That's Extensions, Media Capture, Profile switcher, and the tab counter. The menu button is always shown.
- Pick 3 to 6 actions for the bottom bar and drag to reorder them. You can choose from Back, Forward, Home, Reload, Bookmark, Share, New tab, Tabs, Downloads, History, Find in page, and Menu.
- Every bottom bar button can have its own long-press action. Tap the hand icon to pick one.
(Thanks to @akshaymaurya26 for suggesting this [#27](https://github.com/jhaiian/ClintGecko/issues/27))
- **Compact bars** makes the address bar and bottom bar shorter.
(Thanks to @wibucter for suggesting this [#44](https://github.com/jhaiian/ClintGecko/issues/44))
- **Button labels** shows a label under each bottom bar button.
- **Also show at the bottom** adds the bottom bar buttons under the address bar when the address bar is at the bottom.
- New **Progress bar** option for the page loading line. Keep **Classic** or switch to the new Material 3 **Squiggle**.
(Thanks to @RENBOWS for suggesting this [#77](https://github.com/jhaiian/ClintGecko/issues/77))
- **Search bar shape** moved here. It's used by the address bar, the search screen, and the homepage.

Compact bars, button labels, and the bottom row need a restart. Clint asks first, and if you pick **Later** it restarts when you leave the page.

---

### Pinned Extensions

- Pin an extension from the extensions panel in the menu or from its details page. Its icon and badge show up next to the address bar. Tap it to use the extension, or long press it to open its settings.
- You can also pin an **Extensions** button. It opens the extensions panel as a popup.
- How many fit depends on your screen. Phones show 2, medium screens show 4, and large screens show 6. Extra pinned extensions go to the top of the Extensions popup, and the Extensions button shows up on its own when there are extras.

---

### Homepage Customization

Homepage settings now have their own page in Settings › Browser › Homepage, with a **Live Preview** at the top. Tap the arrows to see it fullscreen.

#### Header

- **Header Style** shows the logo and title, only the logo, only the title, or nothing.
- **Custom Title** replaces the name on your homepage. Leave it empty to use the default.
- **Show Greeting** adds a greeting above the title based on the time of day.

#### Content

- **Quick Action Buttons** lets you pick which buttons show. You can choose from Bookmarks, History, Downloads, Incognito switch, Settings, Extensions, and Profiles.
- **Section Order** lets you rearrange the search bar, quick actions, favorites, recent sites, and widgets.
- New widgets for a **Clock**, **Continue where you left off**, and **Active downloads**.
- **Recent Sites Shown** from 1 to 10.
- **Voice Search Button** to show or hide the microphone in the search bar.

#### Tiles and Cards

- **Favorites Columns** can be Auto or 3 to 6.
- **Tile Shape** (rounded square, circle, or square), **Tile Size**, and **Tile Labels**.
- **Folder Icon** can show a preview grid of the sites inside or a plain folder.
- **Card Opacity** and **Card Corner Radius**.

#### Background

- New **Solid Color** design with any color you want.
- New **Custom Gradient** design that blends two colors at any angle.
- New **Image Dimming**, **Image Blur**, and **Parallax Scrolling** options for your own photo.
- **Separate Dark Theme Image** lets you use a different photo while the dark theme is on.

#### Profiles

- **Customize For** lets each profile have its own homepage.
- **Separate Favorites** gives a profile its own favorites instead of sharing the default ones.
- **Reset to Default** removes a profile's own homepage settings.

---

### Search Suggestions

Search suggestions are cleaner now and a lot more customizable.

- New **Compact** style, now the default. It drops the boxed icons, card backgrounds, and dividers. The old style is still there as **Cards**.
- Repeated history entries are merged, and history that just repeats what you typed is hidden.
- New **Open tabs** section. Tap **Switch to tab** to jump to a tab you already have open.
- Your homepage favorites show up when the search bar is empty.
- A **Paste & Go** button opens a copied link or text right away.
- Swipe a history suggestion to delete it. Long press a suggestion to fill it into the search bar or remove it.
- The part of a search suggestion you haven't typed yet is now in bold.
- New engine button inside the search field. Tap it to search once with a different engine without changing your settings. Web addresses still open directly.
- The back arrow in the search field is gone, since the back gesture already closes the search screen.

#### Suggestions Settings

Suggestions now have their own page in Settings › Browser › Suggestions.

- **Suggestion style**, **Section order** (Bookmarks first, History first, Web suggestions first, or Mixed), and **Text size**.
- **Web addresses** shows only the domain, the full address, or nothing.
- **Show section titles** and **Show fill arrow**.
- **Bookmark suggestions shown** and **History suggestions shown**.
- Switches for open tabs, favorites, Paste & Go, and the quick engine switch.

#### Custom Search Engines

- You can now add as many custom search engines and suggestion APIs as you want, instead of just one. They work for both normal browsing and Incognito.
- Each one has a name, an optional description, and its URL. The description shows under the name in the pickers.
- Search engines and suggestion APIs now have their own editors, and the `{query}` hint is only shown once.
- Custom engines also show up in the one-time engine picker.
- Your old custom search engine and suggestions API are moved into the list automatically.

(Thanks to @xmiseggs for suggesting this [#62](https://github.com/jhaiian/ClintGecko/issues/62))

---

### Find in Page

Clint now has Find in page!

- Open it from the menu, the text selection menu, or the bottom bar if you add it there. When you type in the address bar, Clint also offers to find that text on the current page.
- Every match is highlighted. The current one stands out, the others are amber, and small markers on the right edge show where the matches are on the page.
- Search options for **Match case**, **Whole word**, **Links only**, and **Regex**.
- **Results** shows every match in a list with the text around it. Tap one to jump to it.
- Your recent searches show up when the bar is empty. You can also paste or search by voice.
- With a keyboard, Ctrl+F opens it, F3 or Ctrl+G goes to the next match (add Shift to go back), and Esc closes it.

#### Find in Page Settings

New **Find in page** page in Settings › Browser.

- **Show bar at the top** puts the find bar under the top toolbar instead of above the keyboard.
- **Dim the page** darkens everything except the matches.
- **Match markers on the edge**, **Remember search options**, and **Suggest in the address bar**.
- **Save recent searches** and **Clear recent searches**. Nothing is saved in private tabs.

(Thanks to @NielSync and @rayfonz for suggesting this [#90](https://github.com/jhaiian/ClintBrowser/issues/90) [#113](https://github.com/jhaiian/ClintBrowser/issues/113))

(Thanks to @NielSync for the PR that started this [#103](https://github.com/jhaiian/ClintBrowser/pull/103))

---

### Tabs

#### Pinned Tabs

You can now pin tabs from the tab's menu in the tab manager or the tab strip.

- Pinned tabs stay at the start of your tabs and show as a small icon in the tab strip.
- **Close all tabs**, **Close other tabs**, closing duplicates, and auto-closing inactive tabs all skip pinned tabs.
- Pinned tabs are kept loaded in the background longer than other tabs.
- A pinned tab can't be in a group.

#### Sort Tabs and Group by Site

- New **Sort tabs** option in the tab manager's ⋮ menu. Sort by **Last used**, **Site**, or **Title**. Pinned tabs stay first and groups stay together.
- New **Group by site** option. It puts every site that has 2 or more ungrouped tabs into its own group, with a name and color picked for you.

#### Recently Closed

New **Recently closed** list in the tab manager's ⋮ menu.

- It keeps your last 25 closed tabs. Incognito tabs are never saved.
- Tap one to reopen it, and it goes back into its group.
- Remove tabs one by one or tap **Clear all**.
- The list is cleared when you delete your browsing history or remove a profile.

#### Close Tabs with Back

New **Close Tabs with Back** setting in Settings › Look and feel.

- **Tabs opened from links** (default) closes a tab opened from a link and takes you back to the tab that opened it.
- **Any tab** closes the current tab and switches to the last tab you used. Pinned tabs stay open.
- **Never** only goes back to the previous page.

(Thanks to @Zarif321 and @Iconicspectre99 for suggesting this [#122](https://github.com/jhaiian/ClintBrowser/issues/122) [#114](https://github.com/jhaiian/ClintBrowser/issues/114))

---

### Custom Tabs

Clint now supports Custom Tabs, so apps that open links in an in-app browser can use Clint for it.

- Clint shows up as a Custom Tabs browser for apps that look for one.
- Links open in a simple Clint window with a close button, the page title, and the site address.
- The ⋮ menu has **Share**, **Copy link**, and **Open in Clint**.

---

### Download Manager

#### View Modes

The library now has 10 view modes to choose from, **Grid**, **Small grid**, **Extra small grid**, **Big list**, **Large list**, **List**, **Small list**, **Extra small list**, **Compact list**, and **List without images**.

Pinch to zoom in or out to switch between them. The items morph smoothly from one layout to the next.

(Inspired by Kate)

#### Customize Downloads

New **Customize downloads** page in Settings › Downloads, with a live preview of a download and its notification.

- **Progress style** (Ring or Bar) and **Density** (Compact, Comfortable, or Spacious).
- Show or hide **thumbnails**, **speed**, **time remaining**, **source site**, and the **parts bar**.
- Show or hide the **live speed card**, the **download graph**, and the **total speed graph**. **Pause all** stays in the menu when the speed card is hidden.
- **Default sorting** for the library.
- **Tapping a finished download** can open the file, show its details, or share it.
- **Details menu actions** lets you choose which actions show up in a download's details.
- Notification options for **Action buttons**, **Speed and time left**, **Progress bar**, and **Quiet completion**.

(Thanks to @iHarryPotter178 for suggesting this [#88](https://github.com/jhaiian/ClintBrowser/issues/88))

#### Live Updates

On Android 16 and newer, active downloads now show as a live update on the status bar, the lock screen, or the island on supported phones. It shows the percentage in the status bar and has Pause and Cancel buttons. It's on by default, and you can turn it off with **Live updates** in Customize downloads. If Android is blocking it for Clint, a shortcut takes you to the right system setting.

#### Saved Locations

You can now save several download folders in Settings › Downloads › **Saved locations** and pick where each download goes right from the download dialog. This works for links, manual downloads, and MEGA.

#### Use Any Download Manager

The **Download manager** setting has a new **Custom app** option, so you can send downloads to any download manager you have installed, like AB Download Manager.

Third-party download managers now get the site's cookies, User-Agent, and referrer, so downloads that need your login keep working. Cookies can give full access to your account on that site, so Clint warns you about this at the top of the dialog. Only pick a download manager you trust.

(Thanks to @TivyxLab and @pal246 for suggesting this [#18](https://github.com/jhaiian/ClintGecko/issues/18) [#80](https://github.com/jhaiian/ClintGecko/issues/80))

#### Links From Other Apps

When another app sends a link to Clint's download manager, only the download dialog shows up now, right on top of that app. Before, the whole Downloads screen opened. Clint also uses the cookies, User-Agent, referrer, and file name the other app sends with the link.

(Thanks to @Subbarao6338 for reporting this [#67](https://github.com/jhaiian/ClintGecko/issues/67))

#### Play Before You Download

Video downloads now have a **Play** button in the download dialog. It opens the video in Clint's player with the same User-Agent, referrer, and cookies as the download, so you can check it before saving.

#### More Reliable Downloads

- Downloads that can't be resumed now wait up to an hour for a stalled connection to come back. Before, they failed after 60 seconds and started over from zero.
- On Android 8 to 13, Clint keeps Wi-Fi awake while downloading so it doesn't go into power saving with the screen off.
- If Android stops a download job, downloads that can't be resumed move to the foreground service instead of being stopped.
- **Pause all**, bulk pause, and the notification's Pause button no longer pause a download that can't be resumed once it has started, since that would throw away its progress.
- If a server starts refusing extra connections with a 403 error, Clint now uses fewer connections instead of failing, just like it already did for 429 errors. It also remembers the lower number for that server.
- A connection that gets no data for 15 seconds now reconnects on its own.
- Pausing now stops a download right away.
- Changing the number of concurrent downloads now applies right away.
- Queued downloads show their place in the queue and their details.

---

### Media Capture

Media Capture got a redesign.

- Media info now wraps onto more lines, so the size, codec, bitrate, and duration are never cut off.
(Thanks to @anonymous-shanks for suggesting this [#40](https://github.com/jhaiian/ClintGecko/issues/40))
- New **Select multiple** mode with **Select all** and **Deselect all**. The header shows how many you picked and their total size. Download them all at once from one dialog, or add them to Downloads paused.
(Thanks to @anonymous-shanks for suggesting this [#39](https://github.com/jhaiian/ClintGecko/issues/39))
- New **Hide small media** setting in the Media Capture settings. It hides anything smaller than the size you pick, in KB or MB, with a few presets. Subtitles and media with an unknown size always stay visible. A banner shows when the filter is on, with a **Show all** button and a "Showing X of Y" count.
(Thanks to @anurag565 for suggesting this [#104](https://github.com/jhaiian/ClintBrowser/issues/104))
- The sheet no longer goes under the navigation bar or the keyboard.

---

### Pop-ups and Sign-ins

#### Let Extensions Handle Pop-ups

New **Let extensions handle popups** setting in Settings › Look and feel. It's on by default.

When you have a content blocker like uBlock Origin installed, it now decides which pop-ups to block. Blocked pop-ups disappear quietly, and the rest open without asking, just like in Firefox. Without a content blocker, you still get the popup alert like before. Turn it off if you want every pop-up to another site to ask first.

(Thanks to @anonymous-shanks for reporting this [#79](https://github.com/jhaiian/ClintGecko/issues/79))

#### Sign In With Google and Others

Signing in with Google and other accounts that use a pop-up now works. Before, you'd pick your account and get stuck on a blank white page. Pop-ups now open in the window the website created, so the site that opened it can still talk to it.

- If you decline a pop-up, the website now knows it was blocked.
- When a pop-up closes itself, you go back to the tab that opened it.

(Thanks to @fajarrasyid for reporting this [#84](https://github.com/jhaiian/ClintGecko/issues/84))

---

### Parental Controls

New **Parental controls** page in Settings, under Protection.

#### Parental Password

- Set a password that only you know. It's separate from your phone's screen lock and needs at least 4 characters.
- Once it's set, changes that could weaken your protection ask for it first.
- The password is never saved as plain text.
- After too many wrong tries, it locks you out for a while. Each lockout lasts longer, up to 30 minutes.
- If you forget it, it can't be recovered.

#### What It Protects

You can turn protection on or off for each area. Turning one off needs the password.

- **Website Blocker** asks for it before you turn the blocker off or delete its lists and websites.
- **Extensions** asks for it before you open, turn off, or remove an extension, take away its private browsing or site access, or open extension pages like `about:addons`. Unlocking a page only works for that tab and that page.
- **History** asks for it before you delete history entries, clear all history, remove search suggestions, delete browsing data that includes history, or turn on clearing history on exit.
- **Backup restore** asks for it before you restore a backup.

#### Harder to Turn Off Website Blocker

Even without a password, Website Blocker is now harder to turn off on a whim. Turning off the blocker, an active category, or Additional Websites, or resetting or deleting protected lists, now makes you wait 30 seconds and then type a random 6-character code. The toggle in the browser menu no longer turns it off in one tap either. If you set a parental password, it replaces the wait and the code.

(Thanks to UnbeatenPlayzYT from Discord for suggesting this)

---

### Performance Boost

New **Performance boost** page in Settings, under Advanced. Turn these on if pages lag or Clint crashes on heavy sites. Each switch tells you what you gain and what you give up.

- **Reduce blur effects** skips the frosted glass blur behind headers, menus, and cards.
- **Turn off WebGL** stops sites from using 3D graphics, which saves a lot of GPU memory.
- **Limit to 30 frames per second** makes the GPU and battery work less.
- **Reduce animations** asks sites to skip transitions and other moving effects.
- **Stop animated images** shows GIFs as still pictures.

Changes apply to pages you open next, so reload your open tabs to feel the difference.

---

### Website Colors

New **Website colors** option in Settings › Accessibility.

- **Original colors** shows websites the way they are.
- **Grayscale** replaces all colors with shades of gray.
- **Sepia** gives pages warm brown tones, like an old photo.
- **Black and white** uses only black and white for the strongest contrast.
- **Monochrome** uses shades of a single color that matches your theme.

It applies to all your open tabs right away, no reload needed.

(Thanks to UnbeatenPlayzYT from Discord for suggesting this)

---

### A New Setup

The first-time setup has been redesigned from scratch, with an animated picture for every step and a step counter at the top.

- The welcome screen shows what Clint can do before you agree to the terms.
- **Look** has your theme, accent color, and the pure background option. Only a few accent colors show at first. Tap **Show all colors** to see the rest.
- **Layout** has the address bar position, menu style, and **Hide toolbars while scrolling**.
- **Search** lets you pick your search engine, now with each engine's icon and a preview.
- **Privacy** has Enhanced Tracking Protection, cookie protection, fingerprinting protection, removing tracking parameters, Global Privacy Control, and Do Not Track.
- **Security** has HTTPS-Only Mode, Secure DNS, WebRTC protection, clear data on exit, and screenshot blocking.
- **Add superpowers** recommends uBlock Origin, Dark Reader, Bitwarden, SponsorBlock, I still don't care about cookies, and Violentmonkey, and you can add any of them in one tap. They're only downloaded from addons.mozilla.org if you tap **Add**.
- **Notifications** (Android 13 and newer) and **Default browser** steps, then you're all set.

---

### Faster Startup

- Fixed the first page sometimes staying blank for up to 8 seconds after opening the app. Clint and GeckoView kept waiting on each other at startup.
- Your tabs now start loading right away instead of waiting for Clint's built-in extension to be ready.
- Clint now saves its built-in scripts, so they're ready the moment GeckoView starts.
- GeckoView now starts as soon as you open the app, while the window is still being created, just like Firefox does.
- The address bar no longer goes blank while Clint is starting.
- Coming back to Clint is faster. The tab you were on stays active while the app is in the background, so the page shows right away instead of being redrawn.
- Fixed taps and scrolls not working right after coming back to Clint and then being applied all at once.
(Thanks to @xmiseggs for reporting this [#37](https://github.com/jhaiian/ClintGecko/issues/37))

---

### New Languages

Clint is now available in:

- **Simplified Chinese** (简体中文)
- **Vietnamese** (Tiếng Việt)
- **French** (Français)
- **German** (Deutsch)
- **Arabic** (العربية)

(Thanks to @Linyesantan for the Simplified Chinese translation [#116](https://github.com/jhaiian/ClintBrowser/pull/116))

---

## Improvements

- New **Strip HTTP/HTTPS/WWW from URLs** setting in Settings › Look and feel. It hides `http://`, `https://`, and `www.` in the address bar and the tab tray. It's on by default.
- Hiding the toolbars while scrolling no longer resizes the page, so the page doesn't jump around or reflow.
(Thanks to Wibu CTer from Discord for suggesting this)
- The toolbars now follow your finger when they hide on scroll and settle when you let go. Before, they snapped after you scrolled a certain distance, which made them jump back and forth on slow scrolls.
- Long pressing an image now finds it even when it's under another layer. It also works with background images, `<picture>` images, lazy loaded images, SVGs, and canvases, and picks the largest version of the image.
(Thanks to @HatoGreyrat for suggesting this [#74](https://github.com/jhaiian/ClintBrowser/issues/74))
- Long pressing a linked image now shows the image actions too, like **Download image**, **Preview image**, **Open image in new tab**, **Copy image**, and **Share image**.
- Opening a MEGA link now shows a floating **Download from MEGA** button instead of opening the download dialog right away.
(Thanks to @Zarif321 for suggesting this [#109](https://github.com/jhaiian/ClintBrowser/issues/109))
- History now keeps everything until you clear it. Before, only your last 50 sites were kept.
(Thanks to @Iconicspectre99 for reporting this [#114](https://github.com/jhaiian/ClintBrowser/issues/114))
- You can now swipe snackbars away instead of waiting for them to disappear.
(Thanks to @anonymous-shanks and @NielSync for suggesting this [#78](https://github.com/jhaiian/ClintGecko/issues/78) [#90](https://github.com/jhaiian/ClintBrowser/issues/90), and to @NielSync for the PR that started this [#101](https://github.com/jhaiian/ClintBrowser/pull/101))
- The notification icon is bigger now, so it's the same size as other apps.
(Thanks to @RENBOWS for suggesting this [#76](https://github.com/jhaiian/ClintGecko/issues/76))
- Every finished download now shows up in your gallery and other apps right away, including images saved from blob and data links and Media Capture streams.
(Thanks to @Linyesantan for the fix [#117](https://github.com/jhaiian/ClintBrowser/pull/117))
- New **Bookmarks** entry in Settings › Browser.
- About now has a **More apps by the developer** section with Kate, Lucky, and Clint Browser.

---

## Other Changes

- Updated Privacy Policy and Terms of Service.

I added profiles, parental controls, the video player, Custom Tabs, pop-ups, recently closed tabs, Find in page, and the new download options to the Privacy Policy. The big one is third-party download managers. They now get the site's cookies so downloads that need your login keep working, so I explained what that means and why you should only pick one you trust. I also added that finished downloads now show up in your gallery, that the add-on icons in setup are loaded from Mozilla, and the new live update permission. The Terms of Service now has sections for the video player, third-party download managers, and parental controls. As always, nothing leaves your device except what each feature needs to work.

- The store listings are now translated into Vietnamese, French, German, and Arabic too.

---

## Dependency Updates

- Bumped GeckoView from `159.0.20261022150525` to `160.0.20261116130455`.
- Bumped Android Gradle Plugin from `9.5.0` to `9.5.1`.
- Bumped Gradle from `9.8.2` to `9.9.1`.
- Bumped BouncyCastle from `1.86` to `1.87`.
- Added AndroidX Browser `1.10.0` for Custom Tabs.

---

## Bug Fixes

- Fixed links opened in a new tab from an Incognito tab opening in a normal tab. They now stay in Incognito, and so do images opened in a new tab.
(Thanks to @NielSync for reporting and fixing this [#90](https://github.com/jhaiian/ClintBrowser/issues/90) [#100](https://github.com/jhaiian/ClintBrowser/pull/100))
- Fixed resuming a download after its link expired marking it as complete. Some servers send a playlist or a page instead of the file, and Clint deleted the part you already had and saved that instead. Now it keeps your progress and tells you the link expired.
(Thanks to @DarkHorse313 for reporting this [#86](https://github.com/jhaiian/ClintGecko/issues/86))
- Fixed downloads doing nothing on sites that remove the file link right after you tap Download, like the **Download** button for raw files on GitHub.
(Thanks to @cabinz3q for reporting this [#48](https://github.com/jhaiian/ClintGecko/issues/48))
- Fixed pausing and quickly resuming a multi-part download starting every part over from the beginning.
- Fixed the link long-press sheet showing "null" instead of the link's text, and showing a different address than the real link.
- Fixed bottom sheets closing on their own after a quick scroll.
- Fixed the browser menu flickering when dragged to the top of the screen.

---

## Donation

Thank you to **Stefan Zipperer** for donating $5.28 through PayPal!

Every bit of support helps me keep working on Clint. Thank you so much!

---

# v1.0.5

## What's New

### MEGA Downloads

You can now download straight from MEGA links!

- Open a MEGA file or folder link and Clint offers to download it for you.
- Folder links open a picker where you can select all, keep the folder structure, skip files you already added, and download on Wi-Fi only.
- MEGA downloads can be paused, resumed, and split into multiple parts like any other download.
- Files are decrypted on your device while they download. The key in the link never leaves your phone.
- Clint gets a fresh download link from MEGA every time a download starts or retries, so old links don't break your downloads.
- Quota limits and broken links now show a clear message instead of a vague error.
- Don't want it? Turn off **Detect MEGA links** in Settings › Downloads.

---

### Download Manager

#### Add Without Starting

New **Add** button in the bottom left of every download dialog. It puts the download in your list paused so you can start it later.

- It works for links, streams and Media Capture, blobs, MEGA files and folders, redownloads, and manual downloads.
- It skips the mobile data and battery prompts, since nothing is downloading yet.
- It's turned off while you have a scheduled start set.
- Paused blob downloads are kept safe in app storage, so they survive a restart.

(Thanks to @anonymous-shanks for suggesting this [#32](https://github.com/jhaiian/ClintGecko/issues/32))

#### Refreshing Links

- Each download now remembers the page it came from, separately from the Referer header. Refreshing a link takes you back to the right page instead of just the site's home page or the video player's site. The Properties dialog shows both.
- While you're refreshing a link, picking a video in Media Capture offers to update the paused download right away.
- Updating a link now sends the same User-Agent, Referer, and cookies as the download, skips the check when the link didn't change, ignores error pages, and tells you when a link opens a web page instead of a file.

(Thanks to @DarkHorse313 for reporting this [#16](https://github.com/jhaiian/ClintGecko/issues/16))

#### Download History

New **Save download history** and **Save Incognito download history** switches in Settings › Downloads. Turn one off and finished downloads from that mode won't stay in your Downloads list. The file and the completion notification stay either way. Unfinished, paused, and failed downloads are always kept so you can resume or retry them.

(Thanks to @anonymous-shanks for suggesting this [#32](https://github.com/jhaiian/ClintGecko/issues/32))

#### Duplicate File Handling

New **Duplicate file handling** setting in Settings › Downloads.

- **Always ask** lets you choose what to do each time.
- **Add a duplicate** keeps both files and adds a number to the new one.
- **Overwrite existing file** replaces the old file.

The automatic options only kick in when the existing download is already finished.

#### Other Download Changes

- The Downloads library remembers whether you used grid or list view.

(Thanks to @anonymous-shanks for suggesting this [#32](https://github.com/jhaiian/ClintGecko/issues/32))

---

### Faster and Smoother GeckoView

This update makes GeckoView a lot lighter on your phone, so the whole browser should feel faster.

#### Tab Switching

- Switching tabs is faster. Before, every switch made GeckoView re-save and clean up every tab running in the background. Now each background tab is only put to sleep once.
- The tab you're looking at now gets top priority, so Android is less likely to kill it when your phone is low on memory.
- Clint keeps fewer tabs active in the background on phones with less RAM. It keeps 1 on low-RAM phones, 2 under 3 GB, 4 under 5 GB, and 6 on everything else.
- Rotating the screen, folding or unfolding your phone, resizing the window, and plugging in a keyboard no longer reload all your tabs.

#### Startup and Page Loads

- Clint now loads its built-in scripts once and keeps them in memory. Before, it read them from the app file every time you opened a tab, loaded a page, or came back to the app.
- Some of the work GeckoView needs is now done in the background while it starts up, so the first page loads sooner.
- Clint makes fewer system checks on every page you open.

#### Memory and Battery

- On Android 14 and newer, GeckoView's image cache is cleared when you leave the app. Android stopped sending the low memory signal Clint used for this.
- Tab thumbnails are now resized in the background instead of slowing down the screen.
- Fixed a memory leak where a closed browser window could stay in memory.

---

### Media Capture

#### Better Detection

Media Capture now finds streams on a lot more sites.

- It catches playlists served without a file extension or with an unusual file type.
- It recognizes DASH manifests by their content.
- It no longer misses media that loads before a tab is fully set up, or media loaded by a service worker.
- It skips links it already listed.
- It keeps your results when a page only changes the part after `#` in its address.

(Thanks to @Ahmedal2022 for the patch that started this [#36](https://github.com/jhaiian/ClintGecko/issues/36))

#### YouTube

YouTube protects its videos in a way Media Capture can't save.

- If YTDLnis is installed, opening Media Capture on YouTube sends the page straight to YTDLnis.
- If it isn't, Media Capture explains why YouTube can't be captured and shows a **Get YTDLnis** button that opens its latest release.

---

### Incognito

- New **Incognito search engine** and **Incognito search suggestions** settings. Incognito can now use a different search engine and suggestions provider than normal browsing, and each one can have its own custom entry. Both start as **Same as normal**, so nothing changes until you pick something. Searches, suggestions, the search hint, and the search engine homepage all follow the mode of the tab you're in.
- A silent notification now shows while Incognito tabs are open. Tap it to close all of them at once. It works right from the notification, so you stay in whatever app you're using.
- New **Remember browsing mode** option. If you were last using Incognito, Clint opens in a fresh Incognito tab on the homepage. Your Incognito tabs are still never saved. It's off by default.

(Thanks to @anonymous-shanks for suggesting the notification and Remember browsing mode [#32](https://github.com/jhaiian/ClintGecko/issues/32))

---

### Accessibility

New **Accessibility** page in Settings.

- **Automatic font sizing** keeps website text in sync with your Android font size.
- Turn it off to pick your own **Font size** for websites, anywhere from 50% to 200%, with a live preview.
- **Zoom on all websites** lets you pinch to zoom even on sites that try to block it.

(Thanks to @fajarrasyid and @xmiseggs for suggesting this [#24](https://github.com/jhaiian/ClintGecko/issues/24) [#35](https://github.com/jhaiian/ClintGecko/issues/35))

---

### Unverified Extensions

You can now install extensions that Mozilla hasn't signed. Before, these just failed with an error. Now Clint warns you first and installs only if you tap **Install anyway**.

- These extensions don't update on their own.
- Clint loads them again every time it starts.
- Removing one also deletes the file Clint kept for it.

Only install ones you trust.

---

## Improvements

- **Delete browsing data** now actually follows the time range you pick. Before, cookies, site data, cache, site settings, and tabs were always deleted for all time. Now only cookies from that range, data from sites you visited in that range, site settings you changed in that range, and tabs you used in that range are removed.
- **Tabs start at bottom** now really reverses the tab order, with your first tab at the bottom and newer tabs above it. Groups and drag and drop follow the new order too. An incomplete row now sits at the top of the grid instead of the bottom.
- Long press the address bar to **Copy** the link, **Paste**, or **Paste & Go**.
- The toolbars now hide and show when you scroll, even while a page is still loading.
- New **Full Brightness Image** option in Homepage settings when you use a custom image. It shows your photo as it is, without the dark overlay.
(Thanks to @sankhababu21 for suggesting this [#19](https://github.com/jhaiian/ClintGecko/issues/19))
- Long press the tab counter to open a new tab.
(Thanks to @akshaymaurya26 for suggesting this [#27](https://github.com/jhaiian/ClintGecko/issues/27))

---

## Other Changes

- Updated Privacy Policy and Terms of Service.

I added MEGA downloads, the YTDLnis handoff, unverified extensions, the new Incognito settings, address bar paste, and the download history switches to the Privacy Policy. I also fixed the Delete browsing data part, since it now follows your time range. The Terms of Service now has a MEGA section and covers unverified extensions and YTDLnis. As always, nothing leaves your device except what each feature needs to work.

- Dropped the 32-bit x86 build. GeckoView stopped making x86 builds after version 144, so that APK couldn't run anyway. ARM phones aren't affected.
- The store listings now have screenshots with translated captions for every language, plus a new banner.

---

## Dependency Updates

- Bumped GeckoView from `158.0.20261021001945` to `159.0.20261022150525`.
- Bumped Android Gradle Plugin from `9.4.1` to `9.5.0`.
- Bumped OkHttp from `5.5.0` to `5.5.1`.

---

## Bug Fixes

- Fixed home screen shortcuts restarting the whole browser every time you tapped them, which could crash the app. Shortcuts you already added are updated automatically.
- Fixed the app freezing for several seconds and then showing a black screen when switching between the browser and a frameless shortcut.
- Fixed your open tabs sometimes being restored from an older save after a restart.
- Fixed pages going blank after switching your phone between light and dark mode.
- Fixed the number in the tab counter sitting low and off-center, especially with a larger system font size. With big fonts the counter box now grows to fit the number instead of cutting it off, and the custom theme preview matches.
- Fixed old tab thumbnails sometimes sticking around after a tab was closed.

---

## Donation

Thank you to an anonymous supporter for donating $20.44 through PayPal!

Thank you to **Sharashka USA** for donating $5 through Ko-fi!

Thank you to **Gianluca Acuña** for becoming a $1 member on Patreon!

Every bit of support helps me keep working on Clint. Thank you all so much!

---

# v1.0.4

## What's New

### A Rebuilt Download Engine

Most of this update is under the hood. The download engine got a full review and a lot of fixes, so downloads should be faster, lighter, and much more reliable.

#### Auto Mode

The **Split download parts**, **Max simultaneous parts**, and **Concurrent segments** sliders now have an **Auto** option. Slide all the way to the right to use it.

With Auto, Clint picks the number of connections and adjusts it while downloading. It only adds a connection if that actually makes the download faster. It uses fewer connections on mobile data, in battery saver, or when your phone is running hot. It also remembers what worked best for each server, so the next download from that server starts at the right number.

Auto is the new default. If you already changed these sliders, your settings stay the same.

#### More Reliable

- Retries now wait longer each time instead of retrying every 5 seconds forever. The default is 10 retries, and you can still set 0 for unlimited.
- A failed attempt keeps the progress it already made instead of starting over.
- If copying a finished download to your chosen folder fails, only the copy is retried. Before, the file was deleted and downloaded again, forever.
- Downloads can continue in the background even when Android won't let Clint start a foreground service.
- Downloads paused because of no network, Wi-Fi only, or a schedule now resume correctly after a restart.
- Unfinished files now end in `.part` and get their real name once they're done.
- Leftover temporary files are cleaned up.

#### Faster and Lighter

- Downloads to a folder you chose on your device or SD card are now written straight there, instead of being downloaded first and then copied at 100%.
- Stream downloads use a lot less storage. A 4 GB video with separate audio used to need about 12 GB written. Now it's about 8 GB.
- Much fewer disk writes, which means less work for your phone during fast downloads.
- Downloads no longer compete with the rest of the app for resources.
- Fewer notification updates, so notifications don't get stuck or skipped.

#### Streams and Live Recordings

- Pausing, retrying, or restarting the app no longer deletes a live recording. It picks up where it left off.
- A live recording that keeps failing now saves what it already has instead of failing completely.
- Fixed many DASH streams that didn't download at all.
- Streams with unsupported encryption now show a clear message right away, instead of failing only after everything was downloaded.

---

### Page Translation

You can now translate pages right inside Clint! It uses Firefox's own translation engine, so everything happens **on your device**. The page text never leaves your phone. The only thing downloaded is the language files, and they come from Mozilla.

- A translate bar slides in under the address bar. Pick the source and target languages, then tap **Translate**. Tap **Show original** to switch back.
- The bar shows up when Clint detects a page in another language, from the new **Translate page** item in the menu, or from the translate button in the address bar.
- The bar's menu has **Always translate**, **Never translate** for a language, and **Never translate this site**.
- The bar hides by itself after a few seconds. You can also swipe it up or close it.
- Clint remembers the last language you translated to.
- New **Translations** page in Settings › Browser › Tools. From there you can turn the offer and the address bar button on or off, set Offer / Always / Never for each language, manage sites that are never translated, and download or delete language files.

---

### Enhanced Tracking Protection

New **Enhanced Tracking Protection** setting in Settings › Privacy & Security, with three levels:

- **Standard** (default): Blocks cryptominers and social media tracking cookies. In private tabs it also blocks tracking content and email trackers.
- **Strict**: Everything in Standard, plus tracking content and social media trackers in **every** tab. Some sites might break.
- **Off**: No tracker blocking.

If a site breaks, you can turn protection off for that site from the site info sheet.

---

### Cookie Protection

The **Block third-party cookies** switch is now a **Cookie protection** setting with three options:

- **Allow all cookies**
- **Total Cookie Protection** (default): Every site gets its own separate cookie jar, so trackers can't follow you from site to site.
- **Block third-party cookies**

If you had turned off third-party cookie blocking before, you'll be on **Allow all cookies**. If you had changed it and then turned it back on, you'll be on **Block third-party cookies**. Everyone else gets Total Cookie Protection.

---

### Site Information

Tap the lock icon in the address bar to see information about the site you're on, just like Chrome and Firefox.

- Whether the connection is secure, plus the site's certificate details (who it was issued to, who issued it, and how long it's valid).
- A warning if you chose to continue past a certificate error.
- How many trackers were blocked on the page. Tap the number to see them grouped by type: social media trackers, cross-site cookies, tracking content, fingerprinters, and cryptominers.
- Every permission you've saved for the site (camera, microphone, location, notifications, clipboard). Tap one to change it, or reset them all at once.
- Shortcuts to Cookies Control and Site settings.

---

### New Look for Settings

All the settings screens have been redesigned.

- A **Search settings** bar at the top of the main settings screen.
- **Support Clint** now has its own card at the top.
- Categories are grouped into **General**, **Protection**, **Downloads & data**, and **Advanced**, with **About** at the end.
- The Browser, Look and feel, and Downloads screens have been reorganized so related settings sit together. The big "Layout" card in Look and feel has been split up, and **Language** is now at the top.
- Updated descriptions on the main settings screen so they match what each screen actually has now.
- On tablets and in landscape, the selected category is highlighted.

---

### Delete Browsing Data

A new **Delete browsing data** screen, similar to Chrome's. Open it from History › ⋮, or from Settings › Privacy & Security › History.

- Pick a time range: Last hour, Last 24 hours, Last 7 days, Last 4 weeks, or All time.
- Choose what to delete: browsing history, cookies and site data, cached images and files, open tabs, and site settings. Each one shows a summary of what it will clear.
- Closed tabs can be restored with **Undo**.
- Your choices are remembered for next time.

---

### New Languages

Clint is now available in:

- **Hindi** (हिन्दी)
- **Indonesian** (Bahasa Indonesia)
- **Brazilian Portuguese** (Português (Brasil))

---

### A Better Error Page

When a page fails to load, you now get a proper error page that matches your theme, including custom themes.

- Each error gets its own message: no internet, site not found, connection refused, timed out, certificate problems, dangerous sites, and many more. Network errors also list a few things to try.
- **Try again** and **Go back** buttons, and a **Details** section with the error code and full URL.
- **Try again** works even when JavaScript is turned off.

---

### New Look for History

- History is grouped into **Today**, **Yesterday**, **Earlier this week**, **Earlier this month**, and **Older**, or by letter when sorted by title.
- Each entry shows the site and the time you visited.
- Tap ✕ to remove an entry, with **Undo** if you change your mind.
- A cleaner selection mode with a **Delete** button.

---

### New Look for Search Suggestions

- Suggestions are grouped into **Bookmarks**, **History**, and **Search suggestions** cards.
- The part of a suggestion that matches what you typed is highlighted.
- URLs are easier to read, without `https://www.` in front.
- To remove a history entry, long-press it.
- A back button in the search field, and the keyboard hides when you scroll the suggestions.
- New switches in Settings › Browser › Search: **Show history in suggestions** and **Show bookmarks in suggestions**.

---

### Website Isolation

New **Website isolation** switch in Settings › Privacy & Security. This is the same feature as Firefox's "Website isolation" in Labs. It runs each site in its own process for better security. It's off by default, and Clint needs to restart after you change it.

---

### Long Shot

No internet? Play a game! Long Shot is a small archery game, like Chrome's dino game.

- It shows up on the offline page, or you can play it anytime by typing `clint://longshot` in the address bar. Typing `clint:` also suggests it.
- Pull back and let go to shoot. Three misses and it's game over.
- After each hit the target moves and gets smaller, and the wind gets stronger. Hit enough and the target starts swinging.
- Hit bullseyes in a row for up to a ×3 multiplier.
- Your best score is saved.

> I don't know how fun it is lol, but give it a try when your internet goes down.

---

## Improvements

- The browser menu now opens instantly. On some phones (like Xiaomi/HyperOS), it used to take a moment to open, and tapping again could close it.
- Pull to refresh is harder to trigger by accident. It no longer starts when you scroll up to the top of a page, and it's blocked on Instagram Reels, TikTok, Facebook Reels, and YouTube Shorts.
- New **Tab groups** switch in Settings › Look and feel. Turn it off if you don't use tab groups. Your tabs stay open.
- New **Buttons at bottom** option in the tab menu's ⋮ menu. It moves the tab count, search, New Tab buttons, and group chips to the bottom so they're easier to reach with one hand.
- New **Open tabs** option in Settings › Privacy & Security › Clear data on exit › Data to clear. It's off by default.
- Pop-ups from the same site now open without asking. Pop-ups to other sites still ask.
- Location requests from websites now have the **Don't ask me again** option, like camera, microphone, and notifications. You also no longer get two dialogs in a row.
- You can now drag the text cursor past the edge of a text field. That means you can reach the end of a long URL in the address bar.
- The segment map now shows one cell per segment again, and the expanded grid scrolls when a stream has a lot of segments.

---

## Other Changes

- Updated Privacy Policy and Terms of Service.

Translation downloads its language files from Mozilla, so I've added it to the Privacy Policy, along with tracking protection, cookie protection, site information, delete browsing data, and the new open tabs option for clear data on exit. I also added a note to the Terms of Service that machine translations can be wrong. As always, everything stays on your device except what's needed to download those files.

---

## Dependency Updates

- Bumped GeckoView from `158.0.20261007201254` to `158.0.20261021001945`.
- Bumped Gradle from `9.8.1` to `9.8.2`.

---

## Bug Fixes

- Fixed the Downloads screen being empty after the app was killed, and new downloads not being saved in that state.
- Fixed pausing and quickly resuming a download sometimes starting it twice.
- Fixed changes to a download's link, cookies, or settings getting reverted while it was downloading.
- Fixed some servers making a download restart over and over.
- Fixed slow or speed-limited downloads pausing and resuming every 30 seconds.
- Fixed being rate limited throwing away most of a download's progress.
- Fixed downloads failing with "Server error 416" when resuming.
- Fixed some HLS streams downloading the whole video for every segment.
- Fixed text fields at the bottom of a page (like Google AI Mode's "Ask anything" box) being covered by the keyboard.
- Fixed the page jumping and a black band showing up when opening or closing the keyboard.
- Fixed fullscreen not working on some embedded video players (like the Dailymotion trailers on FilmAffinity). The screen would flicker and drop out of fullscreen right away.
- Fixed the buttons on the error page not working.
- Fixed a failed download's notification getting stuck when push notifications are off.
- Fixed cancelling a stream conversion leaving an empty file in Downloads.

---

# v1.0.3

## What's New

### Tab Groups

You can finally organize your tabs into groups!

- Select some tabs and tap **Group**, then give the group a name and a color. If all the tabs come from the same site, Clint suggests a name for you.
- Each group sits inside a container tinted with its color. Tap the header to collapse or expand it. A collapsed group shows a small stack of its favicons.
- Drop a tab onto another tab to create a group with both of them, or drop it onto a grouped tab to add it to that group.
- Drag a group by its header to move it around. While you drag it, every group collapses so it moves as a single block.
- The header menu has New Tab in Group, Edit Name and Color, Select Tabs in Group, Ungroup, and Close Group.
- A row of group chips sits under the New Tab buttons. Tap a chip to jump straight to that group.
- New tabs opened from a grouped tab join its group. This includes "Open in new tab" and popups.
- When the current tab is in a group, a **Group Bar** shows the group's tabs as favicons so you can switch between them quickly. You can hide it from the tab menu with **Show Group Bar**.
- Groups and their colors are saved and restored after a restart. Incognito groups are never saved, and a group never mixes normal and incognito tabs.

> Tbh, I don't know if I did a good job. All I know is I've never used tab groups before, so I didn't really know what the convenient way to implement it was.

(Thanks to @BunCat09 for suggesting this [#11](https://github.com/jhaiian/ClintGecko/issues/11))

---

### Tab Strip

- Every tab shows its favicon, title, and a close button. Tabs share the available width and scroll sideways when they don't fit.
- Tap `+` at the end to open a new tab. The strip only shows tabs from your current mode, so incognito tabs never appear next to normal ones.
- Groups appear as colored chips before their tabs. Tap a chip to collapse or expand the group, or long-press it to open the tab menu on that group.
- Long-press a tab for Close Tab, Close Other Tabs, and group options.
- Tabs from a non-default profile show a small dot in the profile's color on their favicon.
- Turn it on or off in Settings › Look and feel › Layout › **Tab strip**. It's on by default on tablets and larger screens and off on phones.

(Thanks to @jamestong420 for suggesting this [#6](https://github.com/jhaiian/ClintGecko/issues/6))

---

### Tab Strip and Group Bar Position

Two new settings in Settings › Look and feel › Layout, **Tab Strip Position** and **Tab Group Bar Position**. Each one can follow the search bar (the default), or always stay at the top or bottom of the screen. Both bars can be shown at the same time, and changes apply right away without a restart.

---

### A Better Tab Menu

- Long-press anywhere on a tab card to drag it. You don't need to aim for the small handle anymore. Long-pressing without moving still starts selection mode.
- Swipe a tab sideways to close it.
- Close a tab, a group, a selection, or all your tabs, and an **Undo** button brings them back exactly where they were. Incognito tabs are never kept for undo, for privacy.
- New **search** button that filters your tabs by title or URL.
- New **Show as list** option in the menu that switches to compact rows with the favicon, title, site, and profile. On wide screens, the list uses multiple columns.

- New **Close duplicate tabs** option. It only shows up when you actually have duplicates, and it keeps the tab you're on.
- Swipe the address bar to open the tab menu, just like Firefox. Swipe down when the address bar is at the top, or up when it's at the bottom. Swiping sideways still switches tabs.

(Thanks to @akshaymaurya26 for suggesting this [#20](https://github.com/jhaiian/ClintGecko/issues/20))

- While dragging a tab, the tab menu now scrolls automatically when you reach the top or bottom.
- The tab menu is lighter and smoother, especially when you have a lot of tabs.

---

### Homepage Favorites

The Favorites section on the homepage is now yours to manage, like Firefox's shortcuts.

- Long-press a tile and drag it to rearrange your favorites.
- Drop a tile onto another tile to make a folder. You can rename a folder, ungroup it, or reorder the sites inside it.
- Long-press a tile for Open in new tab, Edit, Move to folder, and Remove.
- Long-press a site in Recently visited to add it to your favorites.
- Use the new **Add** tile to add any site by name and URL.
- Pick your own image for any tile, or switch back to the site's icon.
- Your favorites are included in settings backup and restore.

(Thanks to @xmiseggs for suggesting this [#4](https://github.com/jhaiian/ClintGecko/issues/4))

---

### Sharper Icons

Say goodbye to blurry little favicons! Icons across the app are now much sharper. That includes your tabs, the tab strip, the group bar, history, bookmarks, suggestions, and homepage tiles. Clint now looks for the best icon the site offers, including SVG icons. If a site doesn't have a good one, Clint uses a high-resolution icon service instead. That only sends the site's address, it's never used in Incognito, and turning off favicons in Data Saver blocks it completely.

"Add to home screen" shortcuts also use these sharper icons now.

(Thanks to @xmiseggs for suggesting this [#4](https://github.com/jhaiian/ClintGecko/issues/4))

---

### Custom Colors

Profiles now have a **Custom color** swatch next to the preset colors (tab groups get one too). Tap it to open the color picker and choose any color you want.

---

### Media Capture

Media Capture now finds every media link on the page, not just the one that's playing. If a site offers 360p, 480p, and 720p, you'll see all of them without switching the quality by hand.

It looks inside video and audio players, links, embedded players, page settings, and popular players like JW Player, Video.js, and Plyr. It also picks up subtitle tracks. Formats that used to show up as `OCTET-STREAM` now show their real name, like MP4, MKV, or MP3.

(Thanks to @34NANAKO34 for suggesting this [#5](https://github.com/jhaiian/ClintGecko/issues/5))

---

## Improvements

- Downloads from links like `video.php` now get their real file extension instead of being saved as `.php`. Clint checks the server's response and the first bytes of the file to work out what it really is.

(Thanks to @34NANAKO34 for reporting this [#5](https://github.com/jhaiian/ClintGecko/issues/5))

---

## Other Changes

- Updated Privacy Policy.

Since Clint now uses Google's icon service as a fallback for sharper icons, I've added it to the Privacy Policy. I also updated it to cover tab groups, homepage favorites, how downloads detect their file type, and how Media Capture scans the page. As always, everything stays on your device except what's needed to fetch an icon.

---

## Bug Fixes

- Fixed desktop mode getting stuck when Save State is enabled. Pages could keep reloading and never leave the desktop site, or two sites could keep bouncing between each other.
- Fixed turning off desktop mode sometimes breaking mobile layouts until the next reload.
- Fixed desktop mode from one tab carrying over to other tabs.
- Fixed turning off desktop mode on a saved site in Incognito being undone on the next page.
- Fixed media players that load videos from script links (like `video.php`) being ignored by Media Capture.
- Fixed closing a tab that came before the current tab sometimes switching you to the wrong tab.

---

# v1.0.2

## What's New

### A Brand-New Download Manager

The Download Manager has been completely redesigned with its own identity.

Before anything else, I want to answer one question:

**Why am I doing this?**

Let's be real. The previous download UI was heavily inspired by 1DM. Don't get me wrong, I love 1DM, but I don't want Clint to be known as a copy of another app. Even though Clint uses a different download engine, most people don't know that, and I don't want its identity to be defined by its similarities to another app.

Clint is growing, and we now have two versions. I want to give the project its own identity, its own design language, and a UI that people can recognize as Clint.

I want people to use Clint because of what Clint offers, not because it reminds them of another app.

I want Clint to be Clint. This rework is another step toward making that happen.

But don't worry, I'm not Supercell. I'm not going to give you a depressing new UI and call it a day. All of my friends like the new UI, so that's a good sign, but I can't speak for everyone. Your feedback is always welcome, and I'm open to suggestions on how to make it even better.

Now, let's talk about what's changed.

The new Download Manager is built around two sections, **Queue** and **Library**, with a cleaner, more modern interface designed to be comfortable to use on any screen size, from small phones to tablets.

---

### Queue

- Live dashboard at the top showing your total download speed, a speed graph for the last minute, peak speed, how many downloads are active and queued, how much is left, an estimate of when everything will finish, and your free storage. Pause All and Resume All are one tap away.
- New download cards with a progress ring around the file's thumbnail. File names wrap instead of getting cut off, and details like speed, time left, running time, and whether a download can be resumed are shown as tags that wrap onto the next line, so everything stays visible.
- Parts map showing which parts of a file are done, downloading, or waiting. For stream downloads, it shows every individual segment along with the exact segment count (for example, "Segments: 775/1032").
- Tap a download to expand it and see its own speed graph with average and peak speed, the full parts or segments map, the source website, quick settings (speed limit, Wi-Fi only, connections), and large Pause and Cancel buttons.
- Up next lists queued downloads in order. Use the arrows to reorder them, or choose Download next to move one to the front.
- Paused and failed downloads have their own groups. Error messages are shown in full.

---

### Library

- Finished downloads are grouped by date: Today, Yesterday, Earlier this week, Earlier this month, and Older.
- Gallery view for photos and videos with real thumbnails and video lengths, or switch to a list view in one tap.
- Real previews throughout the app:
  - Image thumbnails, including SVG
  - Video frames with resolution and duration
  - Album artwork with song title, artist, and duration
  - The first page of PDFs and their page count
  - App icons, app names, and versions for APK files
- Filter by type: Videos, Audio, Images, Documents, Archives, Apps, and Other.

---

### File Details Sheet

The long dropdown menu has been replaced with a bottom sheet. It shows a large preview, the full file name, file details, where the file came from, and how long it took to download. It has big Open and Share buttons and a grid of every other action, including Show in Folder, Rename, Redownload, Copy Link, Copy Name, Copy Path, and Properties. Unfinished downloads also get Settings, New Link, Find Link in Browser, and Download Next.

---

### Gestures and Selection

- Swipe right on a download to pause, resume, retry, or share it. Swipe left to delete it.
- Selection mode now has a bottom action bar for Redownload, Copy Link, Copy Name, Delete, and more.

---

### Download Log

A new **Download Log** setting (Download Settings › General), off by default. When turned on, Clint keeps a detailed log for each download plus a global log covering all downloads, to help diagnose problems. Logs include download settings, server responses, parts and segments with their download URLs, retries, errors, progress, and a summary when a download finishes. Cookies are never recorded.

Open the global log from the Downloads menu, or a single download's log from its details sheet. You can filter to warnings and errors, share the log, or clear it. When the setting is off, nothing is logged, so there is no extra performance or storage cost.

---

### Total Speed Limit

A new **Total Speed Limit** setting (Download Settings › Speed Limit) caps the combined speed of all downloads, on top of each download's own speed limit.

---

## Improvements

### Faster Downloads

- Smarter multi-connection downloads. When a connection finishes early, it now takes over half of the largest remaining part instead of sitting idle, so one slow part no longer holds up the end of a download.
- Truly parallel connections. Multi-connection downloads now open real separate connections instead of sharing a single one on servers that support HTTP/2.
- Lower memory use for stream downloads. Segments are written straight to storage instead of being loaded into memory first, which helps a lot on low-end devices.
- Faster writes with larger buffers.
- Smoother, lighter progress updates, even with a large download history.
- A per-website connection limit to reduce rate limiting when several downloads come from the same site.

### More Reliable Downloads

- A single failing part no longer fails the whole download. Failed parts are retried with gradually longer waits, and a download only gives up after a long period with no progress.
- Safer resuming. Clint now checks that the file on the server hasn't changed before resuming. If it has, the download restarts cleanly instead of producing a corrupted file.
- Size verification. Every finished download is checked against its expected size. If a server cuts the connection early, the download retries instead of being marked complete.
- Downloads continue after the app is closed or killed. Interrupted downloads are queued again and resume automatically instead of being marked as failed.
- No more limit on the number of parts that can be resumed.
- Free space check before starting. If a file won't fit on your device, you'll get a clear message right away instead of a failure partway through.
- Better support for long downloads on Android 14 and newer, using the system's dedicated method for user-started data transfers when possible.

---

## Bug Fixes

- Fixed downloads that were decrypting, merging, or converting not appearing in the Downloading tab.
- Fixed a case where a multi-connection download that switched to a single connection after rate limiting could resume from the wrong position and corrupt the file.
- Fixed downloads that a server cut off early being marked as complete with a truncated file.
- Removed Trim Referer. It caused broken sites.
- Fixed Dimensions Detector not working on DOM players.

- Fixed Upload and Download not working on extensions.

(Thanks to @phanimitravadlamani for reporting this [#15](https://github.com/jhaiian/ClintGecko/issues/15))

- Fixed Upload not working on certain devices.

(Thanks to @TheWeaver786 for reporting this [#13](https://github.com/jhaiian/ClintGecko/issues/13))

- Fixed system navigation covering the pages.

(Thanks to @deniganda for reporting this [#87](https://github.com/jhaiian/ClintBrowser/issues/87))

---

# v1.0.1

## What's New

### Custom Theme

Added a custom theme editor that allows users to individually customize all colors used throughout the app. Include a real-time preview that updates instantly as colors are changed, so users can see the results before applying the theme. Allow users to save, rename, edit, apply, and reuse their custom themes.

---

### Media Capture

Added support for combining muted video streams with separate audio tracks in Media Capture, allowing users to merge them into a single playable video with audio.

If the video has no audio or playback is glitchy, try switching to the software codec. I've received a lot of reports about these issues, and in most cases, I've had to tell users to switch to the software codec because their device's hardware may not properly support the specific codec.

Thank you to @reviewlord for suggesting this [#71](https://github.com/jhaiian/ClintBrowser/issues/71)

---

### Advanced Download Manager

- Handling a foreground timeout properly.
- The Properties dialog will now display the current downloaded segment / total download segments.
- Also the segment average size.
- Made muxing have a real progress percentage tracker instead of being indeterminate.

---

## GeckoView Engine

### Performance & Stability

**Improved battery life and background efficiency**

- Pages now pause when you switch to another app or turn off your screen, then resume when you return.
- Tabs playing audio or video remain active in the background, so your music and videos continue playing.
- When background media playback finishes, the tab automatically pauses to avoid unnecessary resource usage.

**Smarter memory management**

- The browser now responds progressively to memory pressure before performance degrades.
- Background tabs are put into hibernation to free up memory and reload when you return to them.
- Under severe memory pressure, even the currently active tab can hibernate while the app is in the background.
- Cached images are cleared when memory becomes critically low.

**Faster startup with lower memory usage**

- Tabs that haven't been opened no longer load in the background during startup. They load only when you open them.
- Starting the browser with many saved tabs now requires less memory.

**Reduced engine memory overhead**

- GeckoView helper processes no longer perform unnecessary app initialization, reducing memory overhead.

**Bug fixes and reliability**

- Fixed an issue where memory was not properly released after closing tabs.
- Fixed internal lists that could grow indefinitely over time.
- Closed tabs now properly detach from the app, preventing them from unnecessarily retaining memory.
- Improved browser extension tab communication to reduce the chance of messages being lost.

> I'm still finding more ways to improve GeckoView performance.

Also, crashes produced by the Gecko engine can now be seen in Debug & Crash Reports, so you can report them to me and I'll have a solution to fix them. Don't worry, all crash logs are local. Like I said, Clint doesn't have a backend, your data stays on your device.

Bumped GeckoView version from `157.0.20261005135250` to `158.0.20261007201254`.

---

## Privacy And Security

### Tracking protection

- **Strip tracking parameters** (on): Removes trackers like `utm_` and `fbclid` from links before they load. On or off.
- **Fingerprinting protection** (on): Makes it harder for sites to identify you by your browser and device traits. On or off.
- **Send Global Privacy Control** (on): Asks websites not to sell or share your data. Websites may choose to ignore it. On or off.
- **Trim referrer** (on): Shares only the site address, not the full page link, when you follow a link. On or off.
- **WebRTC leak protection** (on in Gecko, off in Browser): Stops websites from finding your real IP address through video call features. Browser adds "Some calls may not connect". On or off.

### Data and device protection

- **App lock** (off): Require your fingerprint, face, or screen lock to open the app. When on, a **Lock after** row appears with these options:
  - Immediately
  - 1 minute (default)
  - 5 minutes
  - 15 minutes
- **Block screenshots** (off): Prevents screenshots and screen recording, and hides the app preview in recent apps. On or off.
- **Incognito keyboard** (on): Asks your keyboard not to learn what you type in Incognito Mode. On or off.
- **Auto-clear clipboard** (off): Opens a picker with these options:
  - Off
  - After 30 seconds
  - After 1 minute
  - After 5 minutes
- **Clear data on exit** (off): Deletes the selected data when you close the app. When on, a **Data to clear** row opens a checklist, with all three ticked by default:
  - Browsing history
  - Cookies and site data
  - Cache

(Thanks to @super585 for suggesting this [#81](https://github.com/jhaiian/ClintBrowser/issues/81))

- **Strict certificate checking** (off), in the first card: Never allow continuing to sites with invalid security certificates. On or off.

---

## Secure DNS

- **Off** — Use your network's default DNS resolver.
- **Increased protection** — Use DNS over HTTPS (DoH) when available. Fall back to regular DNS if the provider is unavailable.
- **Maximum protection** — Use DNS over HTTPS exclusively. Websites won't load if the DNS provider is unavailable.

### DNS Provider

Choose your preferred DNS provider.

- Cloudflare
- Google
- Quad9
- Custom DNS provider

### Custom DNS

Enter a custom DNS-over-HTTPS endpoint URL.

(Thanks to @xmiseggs for suggesting this [#4](https://github.com/jhaiian/ClintGecko/issues/4))

---

## Other Changes

- Added ability to enable `about:config`.

Don't play around on this because it can cause a severe crash that can break your device.

- Added ability to hide quick actions on the homepage.

- Added ability to add a custom URL for the homepage.

- Improved nested scroll.
- Increased all bottom sheet sizes to max 80%. I can't set this to 100 percent because there's a glitch when you scroll too fast, it will glitch.
- The Swipe Refresh Layout will now be disabled on the extensions homepage to fix the bug where scrolling up on the extensions page refreshes it. This is because we can't really inject a JS script inside that, and the refresh layout uses JS to detect if the thing is at the top.
- Updated Privacy Policy.

---

## Bug Fixes

- Fixed Android 10 storage permission.
- Fixed Clipboard permission not working.
- Fixed Autofill not working.
- Fixed notification bug. (Thanks to @Woallin [#9](https://github.com/jhaiian/ClintGecko/issues/9))

---

> There are a lot of requests right now, but I'll get to them eventually. I've just prioritized the donor's request for now because their support helps me personally and supports the project as well. Don't worry, guys! Your issues will be addressed and fixed soon.

---

# v1.0.0

## Introducing Clint Gecko!

Clint Browser is getting a new sibling! Unlike the original Clint Browser, which runs on Android System WebView, Clint Gecko is powered by Firefox's GeckoView engine.

And because of that, Clint Gecko brings extension support and background playback to the Clint experience!

But that's not all. Since Clint Gecko is an official fork of Clint Browser, with the browser engine being the main change, it also retains the built-in ADM (Advanced Download Manager) and Media Capture features, making it easier to download files and capture online media directly from your browser.

---

## 🔥 Key Features

- 🦊 Firefox-based browsing with GeckoView
- 🧩 Browser extension support
- 🎵 Background playback
- 📥 Built-in Advanced Download Manager (ADM)
- 🎬 Built-in Media Capture

---

Clint is no longer limited to one browser engine. You can stick with the original WebView-based Clint Browser or choose Clint Gecko for a Firefox-powered experience with extension support.

And don't worry! The original Clint Browser will continue to be maintained as the lighter version, so you can choose whichever browser suits your needs best.

**Two engines. One Clint. 💜**

---
