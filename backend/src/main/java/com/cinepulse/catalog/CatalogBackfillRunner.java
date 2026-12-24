package com.cinepulse.catalog;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * Idempotent startup backfill ensuring production/demo databases always have
 * the full 61-movie catalog, storyline descriptions, YouTube trailer URLs,
 * and demo events even when Flyway demo migrations (V105-V110) were skipped.
 */
@Component
public class CatalogBackfillRunner {

    private static final Logger log = LoggerFactory.getLogger(CatalogBackfillRunner.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final JdbcTemplate jdbcTemplate;
    private final boolean enabled;

    @Autowired
    public CatalogBackfillRunner(
            @Autowired(required = false) JdbcTemplate jdbcTemplate,
            @Value("${cinepulse.catalog.backfill-enabled:true}") boolean enabled
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.enabled = enabled;
    }

    @Order(0)
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!enabled || jdbcTemplate == null) {
            return;
        }
        try {
            Integer moviesTableCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = 'movies'",
                    Integer.class
            );
            if (moviesTableCount == null || moviesTableCount == 0) {
                return;
            }
            int insertedMovies = insertMissingV107Movies();
            int updatedDescriptions = backfillStorylineDescriptions();
            int updatedTrailers = backfillMissingTrailers();
            int insertedEvents = backfillEventsIfEmpty();
            if (insertedMovies > 0 || updatedDescriptions > 0 || updatedTrailers > 0 || insertedEvents > 0) {
                log.info(
                        "CatalogBackfillRunner applied: moviesInserted={}, descriptionsUpdated={}, trailersUpdated={}, eventsInserted={}",
                        insertedMovies, updatedDescriptions, updatedTrailers, insertedEvents
                );
            }
        } catch (Exception ex) {
            log.warn("CatalogBackfillRunner skipped or partially failed: {}", ex.getMessage());
        }
    }

    int insertMissingV107Movies() {
        LocalDate istToday = LocalDate.now(IST);
        List<Long> genreIds = jdbcTemplate.queryForList("SELECT id FROM public.genres ORDER BY id", Long.class);
        Long fmt2d = queryId("SELECT id FROM public.formats WHERE UPPER(code) = '2D' LIMIT 1");
        Long fmt3d = queryId("SELECT id FROM public.formats WHERE UPPER(code) = '3D' LIMIT 1");
        Long fmtImax = queryId("SELECT id FROM public.formats WHERE UPPER(code) = 'IMAX' LIMIT 1");
        Long langHi = queryId("SELECT id FROM public.languages WHERE LOWER(name) = 'hindi' LIMIT 1");
        Long langEn = queryId("SELECT id FROM public.languages WHERE LOWER(name) = 'english' LIMIT 1");

        int inserted = 0;
        for (int i = 0; i < V107_MOVIES.size(); i++) {
            MovieSeed seed = V107_MOVIES.get(i);
            Long existingId = queryId("SELECT id FROM public.movies WHERE LOWER(title) = LOWER(?) LIMIT 1", seed.title());
            if (existingId != null) {
                continue;
            }
            int idx = i + 1;
            int duration = 128 + ((idx * 9) % 45);
            String cert = CERTS[i % CERTS.length];
            double rating = 8.2 + ((idx % 7) * 0.1);
            int votes = 120 + (idx * 35);
            LocalDate releaseDate = istToday.minusDays((idx % 14) + 1);
            String trailer = TRAILERS_BY_TITLE.get(seed.title().toLowerCase());

            Long movieId = jdbcTemplate.queryForObject(
                    """
                    INSERT INTO public.movies (
                        title, description, duration_minutes, certification, rating, votes_count,
                        release_date, poster_url, backdrop_url, trailer_url, is_active
                    )
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                    RETURNING id
                    """,
                    Long.class,
                    seed.title(),
                    seed.description(),
                    duration,
                    cert,
                    rating,
                    votes,
                    Date.valueOf(releaseDate),
                    seed.posterUrl(),
                    seed.posterUrl(),
                    trailer
            );
            if (movieId == null) {
                continue;
            }
            if (!genreIds.isEmpty()) {
                Long g1 = genreIds.get(i % genreIds.size());
                Long g2 = genreIds.get((i + 2) % genreIds.size());
                jdbcTemplate.update("INSERT INTO public.movie_genres (movie_id, genre_id) VALUES (?, ?) ON CONFLICT DO NOTHING", movieId, g1);
                jdbcTemplate.update("INSERT INTO public.movie_genres (movie_id, genre_id) VALUES (?, ?) ON CONFLICT DO NOTHING", movieId, g2);
            }
            if (langHi != null) {
                jdbcTemplate.update("INSERT INTO public.movie_languages (movie_id, language_id) VALUES (?, ?) ON CONFLICT DO NOTHING", movieId, langHi);
            }
            if (langEn != null) {
                jdbcTemplate.update("INSERT INTO public.movie_languages (movie_id, language_id) VALUES (?, ?) ON CONFLICT DO NOTHING", movieId, langEn);
            }
            if (fmt2d != null) {
                jdbcTemplate.update("INSERT INTO public.movie_formats (movie_id, format_id) VALUES (?, ?) ON CONFLICT DO NOTHING", movieId, fmt2d);
            }
            if (fmt3d != null) {
                jdbcTemplate.update("INSERT INTO public.movie_formats (movie_id, format_id) VALUES (?, ?) ON CONFLICT DO NOTHING", movieId, fmt3d);
            }
            if (fmtImax != null) {
                jdbcTemplate.update("INSERT INTO public.movie_formats (movie_id, format_id) VALUES (?, ?) ON CONFLICT DO NOTHING", movieId, fmtImax);
            }
            jdbcTemplate.update(
                    "INSERT INTO public.movie_cast (movie_id, person_name, role_type, character_name, display_order) VALUES (?, ?, 'ACTOR', 'Lead Role', 1)",
                    movieId, "Featured Cast " + idx
            );
            jdbcTemplate.update(
                    "INSERT INTO public.movie_cast (movie_id, person_name, role_type, character_name, display_order) VALUES (?, ?, 'DIRECTOR', NULL, 2)",
                    movieId, "Featured Director " + idx
            );
            inserted++;
        }
        return inserted;
    }

    int backfillStorylineDescriptions() {
        int updated = 0;
        for (Map.Entry<String, String> entry : STORYLINES_BY_TITLE.entrySet()) {
            updated += jdbcTemplate.update(
                    """
                    UPDATE public.movies
                    SET description = ?
                    WHERE LOWER(title) = LOWER(?)
                      AND (
                        description IS NULL
                        OR BTRIM(description) = ''
                        OR description LIKE 'Now showing in theatres:%'
                        OR description LIKE 'Coming soon to CinePulse partner cinemas:%'
                      )
                    """,
                    entry.getValue(),
                    entry.getKey()
            );
        }
        return updated;
    }

    int backfillMissingTrailers() {
        int updated = 0;
        for (Map.Entry<String, String> entry : TRAILERS_BY_TITLE.entrySet()) {
            updated += jdbcTemplate.update(
                    """
                    UPDATE public.movies
                    SET trailer_url = ?
                    WHERE LOWER(title) = LOWER(?)
                      AND (
                        trailer_url IS NULL
                        OR BTRIM(trailer_url) = ''
                        OR trailer_url LIKE '%placehold.invalid%'
                      )
                    """,
                    entry.getValue(),
                    entry.getKey()
            );
        }
        return updated;
    }

    int backfillEventsIfEmpty() {
        Integer tableCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = 'events'",
                Integer.class
        );
        if (tableCount == null || tableCount == 0) {
            return 0;
        }
        Integer eventCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM public.events", Integer.class);
        if (eventCount != null && eventCount > 0) {
            return 0;
        }
        int inserted = 0;
        for (EventSeed e : DEMO_EVENTS) {
            Long cityId = queryId("SELECT id FROM public.cities WHERE LOWER(name) = LOWER(?) LIMIT 1", e.cityName());
            if (cityId == null) {
                continue;
            }
            inserted += jdbcTemplate.update(
                    """
                    INSERT INTO public.events (
                        title, category, city_id, venue_name, artist_name, description,
                        poster_url, event_date, base_price, available_seats, is_active
                    )
                    SELECT ?, ?, ?, ?, ?, ?, NULL, NOW() + (? || ' days')::interval, ?, ?, TRUE
                    WHERE NOT EXISTS (
                        SELECT 1 FROM public.events ev WHERE ev.title = ? AND ev.city_id = ?
                    )
                    """,
                    e.title(), e.category(), cityId, e.venueName(), e.artistName(), e.description(),
                    e.daysAhead(), e.basePrice(), e.availableSeats(), e.title(), cityId
            );
        }
        return inserted;
    }

    private Long queryId(String sql, Object... args) {
        List<Long> ids = jdbcTemplate.queryForList(sql, Long.class, args);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private record MovieSeed(String title, String posterUrl, String description) {}

    private record EventSeed(
            String cityName,
            String title,
            String category,
            String venueName,
            String artistName,
            String description,
            int daysAhead,
            double basePrice,
            int availableSeats
    ) {}

    private static final String[] CERTS = {"UA", "UA 13+", "U", "UA 16+", "A"};

    private static final List<MovieSeed> V107_MOVIES = List.of(
            new MovieSeed("Aashiqui 2", "/posters/aashiqui-2.jpg", "A fading singing sensation whose career is spiraling downward discovers a raw, extraordinary talent in a small-town bar singer. As he helps her rise to stardom, their passionate love story is tested by his inner demons and self-destructive pride."),
            new MovieSeed("Avengers: Endgame", "/posters/avengers-endgame.jpg", "Adrift in a shattered universe after Thanos erased half of all life, the surviving Avengers assemble one last time for a daring heist through time. Facing impossible odds and heartbreaking sacrifices, they fight to undo the snap and restore the world."),
            new MovieSeed("Dhadak 2", "/posters/dhadak-2.jpg", "Two college students from starkly different social backgrounds fall deeply in love despite deep-rooted prejudices around them. When family hostility and societal pressure threaten to tear them apart, they must fight fiercely for their dignity and future."),
            new MovieSeed("Harry Potter and the Deathly Hallows: Part 2", "/posters/harry-potter-deathly-hallows-2.jpg", "As the final battle for the wizarding world erupts at Hogwarts, Harry, Ron, and Hermione race to destroy Lord Voldemort's remaining Horcruxes. With allies falling and secrets from the past revealed, Harry must make the ultimate stand to end the Dark Lord forever."),
            new MovieSeed("Harry Potter and the Sorcerer's Stone", "/posters/harry-potter-sorcerers-stone.jpg", "On his eleventh birthday, an orphaned boy living with his cruel relatives discovers he is a wizard and is invited to Hogwarts School of Witchcraft and Wizardry. Alongside new friends Ron and Hermione, he uncovers a magical secret guarded deep beneath the school."),
            new MovieSeed("Kabir Singh", "/posters/kabir-singh.jpg", "A brilliant yet short-tempered medical student's life unravels into self-destruction after the woman he loves is forced into an arranged marriage. Consumed by heartbreak and rage, he battles addiction and loneliness while struggling to find redemption."),
            new MovieSeed("KGF Chapter 1", "/posters/kgf-chapter-1.jpg", "Born into poverty with a fierce promise to his dying mother, a ruthless young man rises through the Mumbai underworld to become an unstoppable force. Sent to infiltrate the brutal Kolar Gold Fields, he sparks a rebellion against its tyrannical overlords."),
            new MovieSeed("Krrish 3", "/posters/krrish-3.jpg", "Now living happily with his wife and father, superhero Krrish faces his deadliest threat yet when an evil genius named Kaal unleashes a devastating virus and an army of mutants. To save humanity, Krrish must unlock strength beyond anything he has ever known."),
            new MovieSeed("Mirzapur", "/posters/mirzapur.jpg", "In the lawless heartland of Purvanchal, an iron-fisted mafia don rules a thriving empire of guns and fear until two ambitious brothers cross his path. What begins as a clash of egos escalates into a ruthless war for the throne of Mirzapur."),
            new MovieSeed("Prahaar: The Untold Story of Ujjwal Nikam", "/posters/prahaar-ujjwal-nikam.jpg", "Inspired by the life of India's fearless special public prosecutor, a determined lawyer takes on the most dangerous terror and criminal conspiracies in court. Armed with sharp wit and unwavering resolve, he fights relentlessly to deliver justice."),
            new MovieSeed("Ra.One", "/posters/ra-one.jpg", "A video game designer creates a virtually unbeatable villain who breaks out of the digital world and hunts down his family in real life. To protect his wife and son, the game's heroic avatar G.One is brought into the real world for an electrifying showdown."),
            new MovieSeed("Rockstar", "/posters/rockstar.jpg", "A naive Delhi college student chasing musical greatness learns that true artistry requires experiencing profound heartbreak. As he transforms into a global rock sensation, his forbidden love for a married woman pushes him toward emotional ruin."),
            new MovieSeed("Shershaah", "/posters/shershaah.jpg", "Based on the inspiring true story of Captain Vikram Batra, a spirited young man from Palampur joins the Indian Army and earns his stripes on the battlefield. During the 1999 Kargil War, his fearless leadership and supreme sacrifice turn him into an immortal hero."),
            new MovieSeed("Shiddat", "/posters/shiddat.jpg", "Headstrong and hopelessly in love, a young man crosses continents and borders without a passport just to reach the woman who captured his heart. Driven by blind devotion, his daring journey tests the limits of love, fate, and obsession."),
            new MovieSeed("Spider-Man: No Way Home", "/posters/spiderman-no-way-home.jpg", "With his secret identity exposed to the world, Peter Parker turns to Doctor Strange for a spell to make everyone forget. When the spell fractures the multiverse, iconic villains and unexpected allies from alternate realities pour into New York."),
            new MovieSeed("Street Fighter", "/posters/street-fighter.jpg", "Elite martial artists and underground warriors from around the globe are drawn into a high-stakes tournament orchestrated by a ruthless crime syndicate. As rivalries ignite in the arena, they must unite their signature skills to stop global domination."),
            new MovieSeed("Tere Ishq Mein", "/posters/tere-ishq-mein.jpg", "Bound by an intense, tumultuous passion, two souls collide in a story of fierce devotion, heartbreak, and unspoken longing. As fate pulls them through emotional storms, their love refuses to fade even when everything stands against them."),
            new MovieSeed("The Dark Knight", "/posters/the-dark-knight.jpg", "With Gotham City's organized crime on the ropes, a chaotic mastermind known as the Joker emerges to plunge the city into anarchy. Pushed to his moral limits, Batman must confront his greatest psychological test yet to save the soul of Gotham.")
    );

    private static final Map<String, String> STORYLINES_BY_TITLE = Map.ofEntries(
            Map.entry("Alpha", "In a high-stakes world of covert intelligence, two elite women agents are dispatched on a dangerous mission across snowbound borders to dismantle a rogue syndicate. As buried secrets and shifting loyalties threaten to compromise their operation, they must rely on razor-sharp instincts and unbreakable trust to survive."),
            Map.entry("Animal", "A fierce, emotionally scarred son returns home after an assassination attempt on his ruthless industrialist father. Driven by an obsessive need for his father's approval, he wages a brutal war against rival crime families, spiraling into a dark cycle of vengeance that threatens to consume everyone around him."),
            Map.entry("Avatar: Fire and Ash", "Jake Sully and Neytiri's family confront a devastating new threat on Pandora when they encounter the Ash People, a fierce volcanic Na'vi clan led by Varang. As ancient alliances fracture and human forces close in, the Sullys must fight to protect Pandora's fragile balance from total destruction."),
            Map.entry("Awarapan 2", "Haunted by a past he thought he had left behind, a reformed enforcer is pulled back into the criminal underworld when an innocent life hangs in the balance. Navigating betrayal, redemption, and unforgiving streets, he risks everything for one final shot at peace."),
            Map.entry("Bharat", "Spanning decades of post-independence India, a devoted son makes a lifelong promise to hold his family together after being separated from his father and sister during Partition. Through shifting eras, dangerous jobs abroad, and quiet sacrifices, his journey becomes a testament to resilience and love."),
            Map.entry("Bhoot Bangla", "When a quirky family inherits a centuries-old mansion rumored to be cursed, a skeptical young man teams up with an eccentric paranormal investigator to uncover the truth. Amid hilarious misunderstandings and spine-tingling encounters, they discover a mischievous spirit with unfinished business."),
            Map.entry("Black Panther: Wakanda Forever", "Following the heartbreaking loss of King T'Challa, Queen Ramonda, Shuri, and the warriors of Wakanda struggle to defend their nation from intervening world powers. When a hidden undersea civilization led by Namor rises from the depths, Wakanda must forge a new path and embrace its next protector."),
            Map.entry("Cocktail 2", "Three spirited friends living in London find their carefree bond tested when unexpected romance, career ambitions, and unspoken heartbreaks collide. As boundaries blur between friendship and love, each must confront what they truly want before it is too late."),
            Map.entry("Deadpool", "After a rogue experiment leaves former mercenary Wade Wilson with accelerated healing powers and a twisted sense of humor, he adopts the alter ego Deadpool. Armed with katana blades, relentless sarcasm, and zero filter, he hunts down the man who nearly destroyed his life."),
            Map.entry("Dhurandhar: The Revenge", "Betrayed and left for dead by those he once called allies, a fearless undercover operative resurfaces to dismantle an international cartel from within. With every move watched and time running out, he turns his enemies' deadliest weapons against them."),
            Map.entry("Drishyam: The Conclusion", "Years after outsmarting the law to protect his family, Vijay Salgaonkar faces his toughest reckoning when new forensic evidence and a relentless investigator reopen the case. Forced into one final battle of wits, he must orchestrate an airtight alibi to keep his family safe."),
            Map.entry("Drishyam 2", "Seven years after the fateful night that changed their lives, the Salgaonkar family tries to move forward while living under the shadow of suspicion. When a determined police chief uncovers a fresh lead, Vijay must stay two steps ahead to shield his loved ones from collapse."),
            Map.entry("Eetha", "Set against the vibrant backdrop of folk theatre and rural traditions, a gifted performer battles social prejudice and personal tragedy to keep her art alive. Through passion, grit, and unforgettable music, she transforms her struggle into a triumph of self-respect."),
            Map.entry("Interstellar", "With Earth's crops failing and humanity's survival hanging by a thread, former NASA pilot Cooper joins a daring expedition through a newly discovered wormhole. Leaving his children behind, he journeys across distant galaxies in search of a habitable new home for mankind."),
            Map.entry("Kedarnath", "Set in the breathtaking Himalayan pilgrimage town of Kedarnath, a humble Muslim porter and a spirited Hindu priest's daughter fall deeply in love despite fierce family opposition. As tensions boil over, a catastrophic natural disaster forces them to fight for survival together."),
            Map.entry("KGF Chapter 2", "Now the undisputed ruler of the Kolar Gold Fields, Rocky must defend his empire from ruthless political conspiracies and the brutal warlord Adheera. With enemies closing in from every direction, Rocky unleashes his full fury to fulfill the promise he made to his dying mother."),
            Map.entry("M.S. Dhoni: The Untold Story", "From the quiet railway quarters of Ranchi to the roar of packed international stadiums, Mahendra Singh Dhoni chases an impossible dream of playing cricket for India. Overcoming self-doubt, personal loss, and fierce competition, his calm leadership leads a nation to historic World Cup glory."),
            Map.entry("Maatrubhumi", "Inspired by true acts of valor, an ordinary soldier stationed on a treacherous frontier finds himself holding the line against overwhelming odds. Bound by duty to his comrades and love for his homeland, he makes a stand that echoes across generations."),
            Map.entry("Moon Knight", "Mild-mannered museum gift-shop employee Steven Grant is plagued by blackouts and memories of another life until he discovers he shares a body with mercenary Marc Spector. Drawn into a deadly mystery among Egyptian gods, they must navigate their fractured identities to stop an ancient threat."),
            Map.entry("Pathaan", "An exiled Indian RAW agent is called back into action when a rogue mercenary group threatens to unleash a devastating biological weapon on the country. Racing across continents from snowy tundras to high-speed trains, Pathaan teams up with a mysterious operative to save millions."),
            Map.entry("Pushpa: The Rule", "Having risen from daily-wage laborer to the feared kingpin of the red sandalwood syndicate, Pushpa Raj expands his empire across international borders. As a vengeful police officer and rival politicians close in, Pushpa refuses to bow down, sparking an explosive showdown."),
            Map.entry("Ramayana", "An epic retelling of the timeless Indian saga, following Prince Rama's noble exile, the abduction of Sita by the mighty demon king Ravana, and the grand alliance forged with Hanuman. Across treacherous forests and vast oceans, dharma and devotion clash in a battle for the ages."),
            Map.entry("RRR", "In 1920s British-ruled India, a fearless tribal protector and an ambitious imperial officer form an intense, secret brotherhood without knowing each other's true missions. When their loyalties collide, their bond sparks an unforgettable uprising for freedom."),
            Map.entry("Saiyaara", "Two strangers brought together by music and shared heartbreak discover an unexpected solace in each other's company. As fame and past wounds threaten to pull them apart, their love song becomes the only thing anchoring them."),
            Map.entry("Sanam Teri Kasam", "Cast out by her traditional family, a quiet, awkward librarian finds an unlikely protector in her brooding, misunderstood neighbor. As their fragile bond blossoms into deep love, a cruel twist of fate tests the strength of their devotion."),
            Map.entry("Shang-Chi", "Skilled martial artist Shaun has spent years living quietly in San Francisco until his past catches up with him in the form of the mysterious Ten Rings organization. Forced to confront his estranged father, he must embrace his true heritage to protect both worlds."),
            Map.entry("Sikandar", "A charismatic protector of the powerless takes on a corrupt nexus of politicians and crime lords after a personal tragedy shatters his quiet life. Blending street-smart strategy with relentless courage, he becomes the beacon of hope his city desperately needs."),
            Map.entry("Spider-Man: Brand New Day", "With the world having forgotten Peter Parker's true identity, he navigates college life and lonely nights protecting New York City on his own. When a new wave of organized super-crime emerges, Spider-Man must forge fresh alliances while keeping his secret intact."),
            Map.entry("The Fantastic Four: First Steps", "Set in a vibrant retro-futuristic 1960s world, four astronauts gain extraordinary abilities after a cosmic mission goes awry. Together, Reed, Sue, Johnny, and Ben must balance their tight-knit family bond with the responsibility of defending Earth from the planet-devouring Galactus."),
            Map.entry("Venom", "Investigative journalist Eddie Brock's life unravels when he becomes the host to an alien symbiote with a taste for chaos and dark humor. Struggling to control his monstrous new powers, Eddie must stop a ruthless billionaire from unleashing a symbiote invasion."),
            Map.entry("AdalBadal", "A chaotic mix-up turns the lives of two complete opposites upside down when they unexpectedly wake up in each other's shoes. Packed with witty situational comedy and heartfelt moments, they must survive each other's worlds long enough to reverse the swap."),
            Map.entry("Avengers Doomsday", "As the multiverse fractures under the weight of colliding realities, Earth's mightiest heroes reunite against their most brilliant and ruthless adversary yet—Doctor Doom. With entire timelines hanging in the balance, sacrifice and unity become humanity's last hope."),
            Map.entry("Avengers: Secret Wars", "In the aftermath of multiversal collapse, surviving heroes and villains from across realities are stranded on a patchwork world ruled by absolute power. To restore their universes, the Avengers must lead one final, all-out war across existence."),
            Map.entry("Do Deewane Seher Mein", "Two dreamers chasing big ambitions in a bustling metropolis cross paths during a monsoon night and find themselves drawn into an unpredictable romance. Balancing career pressures, family expectations, and modern love, they discover what it truly means to belong."),
            Map.entry("Godzilla Minus Zero", "In the fragile aftermath of global devastation, humanity faces a terrifying new evolution of the towering Titan that once brought nations to their knees. With conventional weapons failing, survivors must devise a desperate plan before civilization is erased."),
            Map.entry("HOPE", "When a remote coastal town is cut off by a relentless storm, a determined rescue pilot and a local doctor rally the community to keep everyone alive. Through courage, compassion, and quiet heroism, they prove that even in the darkest hour, hope endures."),
            Map.entry("KING", "An aging underworld mentor takes a young, hot-headed protégé under his wing for one final, high-stakes heist across Europe. As old enemies close in and loyalties are put to the ultimate test, the mentor must decide what legacy he will leave behind."),
            Map.entry("Mayday", "Midway across a stormy ocean flight, a seasoned commercial pilot loses all cockpit instrumentation and is forced to make an emergency landing on hostile territory. Fighting against time and armed insurgents, he teams up with an unlikely passenger to bring everyone home."),
            Map.entry("Paradise", "What begins as a dream luxury getaway on a secluded island turns into a tense fight for survival when guests uncover the dark truth behind their host's hospitality. Cut off from the outside world, trust becomes the deadliest gamble."),
            Map.entry("Raaka", "Deep in the lawless badlands, a lone tracker with a mysterious past hunts down a ruthless gang that terrorized a border village. Fueled by grit and raw justice, he turns the hunters into the hunted in a relentless desert showdown."),
            Map.entry("SPIRIT", "A disgraced, hot-tempered police officer is reinstated for one last off-the-books assignment to crack a syndicate that even the law fears. Unpredictable, fearless, and haunted by his past, he plays by his own rules to bring down the empire."),
            Map.entry("Thunderbolts", "A disillusioned team of antiheroes—Yelena Belova, Bucky Barnes, Red Guardian, and Ghost—are coerced into a covert mission no regular hero would take. Trapped in a deadly conspiracy, this dysfunctional crew must learn to trust one another or perish."),
            Map.entry("Vision Quest", "Reconstructed without his original memories, the white Vision embarks on a solitary journey across the globe to rediscover his humanity and purpose. Along the way, echoes of his past force him to confront what truly defines a soul.")
    );

    private static final Map<String, String> TRAILERS_BY_TITLE = Map.ofEntries(
            // 25 titles from V109 + V110
            Map.entry("eetha", "https://www.youtube.com/watch?v=t3yMaCNusoU"),
            Map.entry("maatrubhumi", "https://www.youtube.com/watch?v=fA8-gXDoAk8"),
            Map.entry("adalbadal", "https://www.youtube.com/watch?v=b_04moggCCQ"),
            Map.entry("avengers: secret wars", "https://www.youtube.com/watch?v=qn7kGhbdKS8"),
            Map.entry("hope", "https://www.youtube.com/watch?v=jeI0zKmpXO0"),
            Map.entry("mayday", "https://www.youtube.com/watch?v=om5Un9X720M"),
            Map.entry("raaka", "https://www.youtube.com/watch?v=RKBgVPN0kSk"),
            Map.entry("aashiqui 2", "https://www.youtube.com/watch?v=FyXXgpPqe6w"),
            Map.entry("avengers: endgame", "https://www.youtube.com/watch?v=TcMBFSGVi1c"),
            Map.entry("dhadak 2", "https://www.youtube.com/watch?v=GRq6nXiJdug"),
            Map.entry("harry potter and the deathly hallows: part 2", "https://www.youtube.com/watch?v=mObK5XD8udk"),
            Map.entry("harry potter and the sorcerer's stone", "https://www.youtube.com/watch?v=VyHV0BRtdxo"),
            Map.entry("kabir singh", "https://www.youtube.com/watch?v=RiANSSgCuJk"),
            Map.entry("kgf chapter 1", "https://www.youtube.com/watch?v=-KfsY-qwBS0"),
            Map.entry("krrish 3", "https://www.youtube.com/watch?v=_6Ix1VF_yWM"),
            Map.entry("mirzapur", "https://www.youtube.com/watch?v=5vMWZhHPlaw"),
            Map.entry("prahaar: the untold story of ujjwal nikam", "https://www.youtube.com/watch?v=qGbvEhKhaWA"),
            Map.entry("ra.one", "https://www.youtube.com/watch?v=d9PlHc_qVKw"),
            Map.entry("rockstar", "https://www.youtube.com/watch?v=bD5FShPZdpw"),
            Map.entry("shershaah", "https://www.youtube.com/watch?v=Q0FTXnefVBA"),
            Map.entry("shiddat", "https://www.youtube.com/watch?v=x60tMH7Pz9s"),
            Map.entry("spider-man: no way home", "https://www.youtube.com/watch?v=JfVOs4VSpmA"),
            Map.entry("street fighter", "https://www.youtube.com/watch?v=Xt4X4FvXk2A"),
            Map.entry("tere ishq mein", "https://www.youtube.com/watch?v=9AJsFRNJGZ8"),
            Map.entry("the dark knight", "https://www.youtube.com/watch?v=EXeTwQWrcwY"),
            // 36 titles from V102
            Map.entry("alpha", "https://www.youtube.com/watch?v=QRqGwGwo1Y0"),
            Map.entry("animal", "https://www.youtube.com/watch?v=8FkLRUJj-o0"),
            Map.entry("avatar: fire and ash", "https://www.youtube.com/watch?v=nb_fFj_0rq8"),
            Map.entry("awarapan 2", "https://www.youtube.com/watch?v=ioa69DUHDwc"),
            Map.entry("bharat", "https://www.youtube.com/watch?v=Ea_GKoe81GY"),
            Map.entry("bhoot bangla", "https://www.youtube.com/watch?v=XW1RkKiRnsg"),
            Map.entry("black panther: wakanda forever", "https://www.youtube.com/watch?v=_Z3QKkl1WyM"),
            Map.entry("cocktail 2", "https://www.youtube.com/watch?v=XXxUqLHq1xg"),
            Map.entry("deadpool", "https://www.youtube.com/watch?v=ONHBaC-pfsk"),
            Map.entry("dhurandhar: the revenge", "https://www.youtube.com/watch?v=NHk7scrb_9I"),
            Map.entry("drishyam: the conclusion", "https://www.youtube.com/watch?v=44cAEZ0s_ac"),
            Map.entry("drishyam 2", "https://www.youtube.com/watch?v=cxA2y9Tgl7o"),
            Map.entry("interstellar", "https://www.youtube.com/watch?v=zSWdZVtXT7E"),
            Map.entry("kedarnath", "https://www.youtube.com/watch?v=03-KVRmd3xo"),
            Map.entry("kgf chapter 2", "https://www.youtube.com/watch?v=JKa05nyUmuQ"),
            Map.entry("m.s. dhoni: the untold story", "https://www.youtube.com/watch?v=6L6XqWoS8tw"),
            Map.entry("moon knight", "https://www.youtube.com/watch?v=x7Krla_UxRg"),
            Map.entry("pathaan", "https://www.youtube.com/watch?v=vqu4z34wENw"),
            Map.entry("pushpa: the rule", "https://www.youtube.com/watch?v=1kVK0MZlbI4"),
            Map.entry("ramayana", "https://www.youtube.com/watch?v=1zip1rNaNYs"),
            Map.entry("rrr", "https://www.youtube.com/watch?v=GY4BgdUSpbE"),
            Map.entry("saiyaara", "https://www.youtube.com/watch?v=9r-tT5IN0vg"),
            Map.entry("sanam teri kasam", "https://www.youtube.com/watch?v=XXQaKHlyC1o"),
            Map.entry("shang-chi", "https://www.youtube.com/watch?v=8YjFbMbfXaQ"),
            Map.entry("sikandar", "https://www.youtube.com/watch?v=in6mSwNbXS0"),
            Map.entry("spider-man: brand new day", "https://www.youtube.com/watch?v=8TZMtslA3UY"),
            Map.entry("the fantastic four: first steps", "https://www.youtube.com/watch?v=18QQWa5MEcs"),
            Map.entry("venom", "https://www.youtube.com/watch?v=u9Mv98Gr5pY"),
            Map.entry("avengers doomsday", "https://www.youtube.com/watch?v=Wb8Tq_HD4E8"),
            Map.entry("do deewane seher mein", "https://www.youtube.com/watch?v=hIHR5pNiqPs"),
            Map.entry("godzilla minus zero", "https://www.youtube.com/watch?v=Pu0pH5BuCPM"),
            Map.entry("king", "https://www.youtube.com/watch?v=ICA0FzFn1eE"),
            Map.entry("paradise", "https://www.youtube.com/watch?v=namFQ8wFdIA"),
            Map.entry("spirit", "https://www.youtube.com/watch?v=GOQ5DytuKoc"),
            Map.entry("thunderbolts", "https://www.youtube.com/watch?v=hUUszE29jS0"),
            Map.entry("vision quest", "https://www.youtube.com/watch?v=sXKnmgmbkoE")
    );

    private static final List<EventSeed> DEMO_EVENTS = List.of(
            new EventSeed("Mumbai", "Midnight Symphony Live Tour", "CONCERT", "CinePulse Arena Bandra (Demo)", "Aarav & The Echoes", "Atmospheric live orchestral & indie rock showcase under the stars. Demonstration inventory.", 4, 1499.00, 180),
            new EventSeed("Mumbai", "Laugh Out Loud: Late Night Stand-Up", "COMEDY", "Velvet Room Comedy Club, Lower Parel (Demo)", "Rohan Mehta & Guests", "90 minutes of observational comedy and crowd work. Demonstration inventory.", 6, 599.00, 95),
            new EventSeed("Mumbai", "The Crimson Curtain — Stage Drama", "THEATRE", "Grand Stage Auditorium, Fort (Demo)", "Natya Ensemble", "Contemporary theatrical drama with live acoustic score. Demonstration inventory.", 9, 799.00, 120),
            new EventSeed("Bengaluru", "Neon Synthwave Live Night", "CONCERT", "Indiranagar Sound Dock (Demo)", "Kiran Rao Collective", "Electronic & synthwave concert experience with visual projections. Demonstration inventory.", 5, 1199.00, 150),
            new EventSeed("Bengaluru", "Tech City Comedy Jam", "COMEDY", "Koramangala Loft Stage (Demo)", "Neha Kapoor", "Fresh stand-up special recorded live. Demonstration inventory.", 8, 499.00, 80),
            new EventSeed("Delhi", "Championship Final — Fan Screening", "SPORTS", "Connaught Place Fan Dome (Demo)", "Official Fan Zone", "4K giant-screen live sports screening with stadium acoustics. Demonstration inventory.", 3, 399.00, 220)
    );
}
