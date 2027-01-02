# Changelog

Zmiany w BrowserG. Historia ClintGecko, z którego powstał: [docs/changelog-clintgecko.md](docs/changelog-clintgecko.md).

---

# 0.9.111 (versionCode 120)

- „Szukaj wideo”: ruchome miniatury. Przeciągnij palcem w bok po filmie, a jego miniatura zacznie się ruszać (bez dźwięku) i gra dalej po puszczeniu. Działa jedna naraz: przeciągnięcie po innym filmie przełącza, a po 30 sekundach podgląd sam się kończy.
- Podgląd pochodzi ze strony filmu: krótki film, animacja albo kilka klatek. Gdy strona go nie daje, na miniaturze pojawia się „Brak podglądu”. Log szukania podaje, ile filmów z każdej strony ma podgląd.

---

# 0.9.110 (versionCode 119)

- „Szukaj wideo”: wyniki w siatce, dwa filmy obok siebie (na szerszym ekranie trzy lub cztery), tytuł pod miniaturą, czas na miniaturze.
- Dawna lista zostaje do wyboru: przycisk kolejności nad wynikami albo ustawienia, „Układ wyników”. Wielkość miniatur dotyczy listy.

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

V0.1 (nazwa, applicationId, nawigacja), V0.3 (MPV Alpha, szuflady), V0.5 (znaczniki i TestLab), V0.6 (polski interfejs), V0.7 (foldery kart), V0.8 (edytor menu linków), V0.9–0.9.1 (dolny pasek, dwustrefowy Play).
