const PLACEHOLDER_PATTERN = /^(Now showing in theatres:|Coming soon:|Releasing soon)/i

export const MOVIE_STORYLINES: Record<string, string> = {
  Alpha:
    'In a high-stakes world of covert intelligence, two elite women agents are dispatched on a dangerous mission across snowbound borders to dismantle a rogue syndicate. As buried secrets and shifting loyalties threaten to compromise their operation, they must rely on razor-sharp instincts and unbreakable trust to survive.',
  Animal:
    'A fierce, emotionally scarred son returns home after an assassination attempt on his ruthless industrialist father. Driven by an obsessive need for his father’s approval, he wages a brutal war against rival crime families, spiraling into a dark cycle of vengeance that threatens to consume everyone around him.',
  'Avatar: Fire and Ash':
    'Jake Sully and Neytiri’s family confront a devastating new threat on Pandora when they encounter the Ash People, a fierce volcanic Na’vi clan led by Varang. As ancient alliances fracture and human forces close in, the Sullys must fight to protect Pandora’s fragile balance from total destruction.',
  'Awarapan 2':
    'Haunted by a past he thought he had left behind, a reformed enforcer is pulled back into the criminal underworld when an innocent life hangs in the balance. Navigating betrayal, redemption, and unforgiving streets, he risks everything for one final shot at peace.',
  Bharat:
    'Spanning decades of post-independence India, a devoted son makes a lifelong promise to hold his family together after being separated from his father and sister during Partition. Through shifting eras, dangerous jobs abroad, and quiet sacrifices, his journey becomes a testament to resilience and love.',
  'Bhoot Bangla':
    'When a quirky family inherits a centuries-old mansion rumored to be cursed, a skeptical young man teams up with an eccentric paranormal investigator to uncover the truth. Amid hilarious misunderstandings and spine-tingling encounters, they discover a mischievous spirit with unfinished business.',
  'Black Panther: Wakanda Forever':
    'Following the heartbreaking loss of King T’Challa, Queen Ramonda, Shuri, and the warriors of Wakanda struggle to defend their nation from intervening world powers. When a hidden undersea civilization led by Namor rises from the depths, Wakanda must forge a new path and embrace its next protector.',
  'Cocktail 2':
    'Three spirited friends living in London find their carefree bond tested when unexpected romance, career ambitions, and unspoken heartbreaks collide. As boundaries blur between friendship and love, each must confront what they truly want before it is too late.',
  Deadpool:
    'After a rogue experiment leaves former mercenary Wade Wilson with accelerated healing powers and a twisted sense of humor, he adopts the alter ego Deadpool. Armed with katana blades, relentless sarcasm, and zero filter, he hunts down the man who nearly destroyed his life.',
  'Dhurandhar: The Revenge':
    'Betrayed and left for dead by those he once called allies, a fearless undercover operative resurfaces to dismantle an international cartel from within. With every move watched and time running out, he turns his enemies’ deadliest weapons against them.',
  'Drishyam: The Conclusion':
    'Years after outsmarting the law to protect his family, Vijay Salgaonkar faces his toughest reckoning when new forensic evidence and a relentless investigator reopen the case. Forced into one final battle of wits, he must orchestrate an airtight alibi to keep his family safe.',
  'Drishyam 2':
    'Seven years after the fateful night that changed their lives, the Salgaonkar family tries to move forward while living under the shadow of suspicion. When a determined police chief uncovers a fresh lead, Vijay must stay two steps ahead to shield his loved ones from collapse.',
  Eetha:
    'Set against the vibrant backdrop of folk theatre and rural traditions, a gifted performer battles social prejudice and personal tragedy to keep her art alive. Through passion, grit, and unforgettable music, she transforms her struggle into a triumph of self-respect.',
  Interstellar:
    'With Earth’s crops failing and humanity’s survival hanging by a thread, former NASA pilot Cooper joins a daring expedition through a newly discovered wormhole. Leaving his children behind, he journeys across distant galaxies in search of a habitable new home for mankind.',
  Kedarnath:
    'Set in the breathtaking Himalayan pilgrimage town of Kedarnath, a humble Muslim porter and a spirited Hindu priest’s daughter fall deeply in love despite fierce family opposition. As tensions boil over, a catastrophic natural disaster forces them to fight for survival together.',
  'KGF Chapter 2':
    'Now the undisputed ruler of the Kolar Gold Fields, Rocky must defend his empire from ruthless political conspiracies and the brutal warlord Adheera. With enemies closing in from every direction, Rocky unleashes his full fury to fulfill the promise he made to his dying mother.',
  'M.S. Dhoni: The Untold Story':
    'From the quiet railway quarters of Ranchi to the roar of packed international stadiums, Mahendra Singh Dhoni chases an impossible dream of playing cricket for India. Overcoming self-doubt, personal loss, and fierce competition, his calm leadership leads a nation to historic World Cup glory.',
  Maatrubhumi:
    'Inspired by true acts of valor, an ordinary soldier stationed on a treacherous frontier finds himself holding the line against overwhelming odds. Bound by duty to his comrades and love for his homeland, he makes a stand that echoes across generations.',
  'Moon Knight':
    'Mild-mannered museum gift-shop employee Steven Grant is plagued by blackouts and memories of another life until he discovers he shares a body with mercenary Marc Spector. Drawn into a deadly mystery among Egyptian gods, they must navigate their fractured identities to stop an ancient threat.',
  Pathaan:
    'An exiled Indian RAW agent is called back into action when a rogue mercenary group threatens to unleash a devastating biological weapon on the country. Racing across continents from snowy tundras to high-speed trains, Pathaan teams up with a mysterious operative to save millions.',
  'Pushpa: The Rule':
    'Having risen from daily-wage laborer to the feared kingpin of the red sandalwood syndicate, Pushpa Raj expands his empire across international borders. As a vengeful police officer and rival politicians close in, Pushpa refuses to bow down, sparking an explosive showdown.',
  Ramayana:
    'An epic retelling of the timeless Indian saga, following Prince Rama’s noble exile, the abduction of Sita by the mighty demon king Ravana, and the grand alliance forged with Hanuman. Across treacherous forests and vast oceans, dharma and devotion clash in a battle for the ages.',
  RRR:
    'In 1920s British-ruled India, a fearless tribal protector and an ambitious imperial officer form an intense, secret brotherhood without knowing each other’s true missions. When their loyalties collide, their bond sparks an unforgettable uprising for freedom.',
  Saiyaara:
    'Two strangers brought together by music and shared heartbreak discover an unexpected solace in each other’s company. As fame and past wounds threaten to pull them apart, their love song becomes the only thing anchoring them.',
  'Sanam Teri Kasam':
    'Cast out by her traditional family, a quiet, awkward librarian finds an unlikely protector in her brooding, misunderstood neighbor. As their fragile bond blossoms into deep love, a cruel twist of fate tests the strength of their devotion.',
  'Shang-Chi':
    'Skilled martial artist Shaun has spent years living quietly in San Francisco until his past catches up with him in the form of the mysterious Ten Rings organization. Forced to confront his estranged father, he must embrace his true heritage to protect both worlds.',
  Sikandar:
    'A charismatic protector of the powerless takes on a corrupt nexus of politicians and crime lords after a personal tragedy shatters his quiet life. Blending street-smart strategy with relentless courage, he becomes the beacon of hope his city desperately needs.',
  'Spider-Man: Brand New Day':
    'With the world having forgotten Peter Parker’s true identity, he navigates college life and lonely nights protecting New York City on his own. When a new wave of organized super-crime emerges, Spider-Man must forge fresh alliances while keeping his secret intact.',
  'The Fantastic Four: First Steps':
    'Set in a vibrant retro-futuristic 1960s world, four astronauts gain extraordinary abilities after a cosmic mission goes awry. Together, Reed, Sue, Johnny, and Ben must balance their tight-knit family bond with the responsibility of defending Earth from the planet-devouring Galactus.',
  Venom:
    'Investigative journalist Eddie Brock’s life unravels when he becomes the host to an alien symbiote with a taste for chaos and dark humor. Struggling to control his monstrous new powers, Eddie must stop a ruthless billionaire from unleashing a symbiote invasion.',
  AdalBadal:
    'A chaotic mix-up turns the lives of two complete opposites upside down when they unexpectedly wake up in each other’s shoes. Packed with witty situational comedy and heartfelt moments, they must survive each other’s worlds long enough to reverse the swap.',
  'Avengers Doomsday':
    'As the multiverse fractures under the weight of colliding realities, Earth’s mightiest heroes reunite against their most brilliant and ruthless adversary yet—Doctor Doom. With entire timelines hanging in the balance, sacrifice and unity become humanity’s last hope.',
  'Avengers: Secret Wars':
    'In the aftermath of multiversal collapse, surviving heroes and villains from across realities are stranded on a patchwork world ruled by absolute power. To restore their universes, the Avengers must lead one final, all-out war across existence.',
  'Do Deewane Seher Mein':
    'Two dreamers chasing big ambitions in a bustling metropolis cross paths during a monsoon night and find themselves drawn into an unpredictable romance. Balancing career pressures, family expectations, and modern love, they discover what it truly means to belong.',
  'Godzilla Minus Zero':
    'In the fragile aftermath of global devastation, humanity faces a terrifying new evolution of the towering Titan that once brought nations to their knees. With conventional weapons failing, survivors must devise a desperate plan before civilization is erased.',
  HOPE:
    'When a remote coastal town is cut off by a relentless storm, a determined rescue pilot and a local doctor rally the community to keep everyone alive. Through courage, compassion, and quiet heroism, they prove that even in the darkest hour, hope endures.',
  KING:
    'An aging underworld mentor takes a young, hot-headed protégé under his wing for one final, high-stakes heist across Europe. As old enemies close in and loyalties are put to the ultimate test, the mentor must decide what legacy he will leave behind.',
  Mayday:
    'Midway across a stormy ocean flight, a seasoned commercial pilot loses all cockpit instrumentation and is forced to make an emergency landing on hostile territory. Fighting against time and armed insurgents, he teams up with an unlikely passenger to bring everyone home.',
  Paradise:
    'What begins as a dream luxury getaway on a secluded island turns into a tense fight for survival when guests uncover the dark truth behind their host’s hospitality. Cut off from the outside world, trust becomes the deadliest gamble.',
  Raaka:
    'Deep in the lawless badlands, a lone tracker with a mysterious past hunts down a ruthless gang that terrorized a border village. Fueled by grit and raw justice, he turns the hunters into the hunted in a relentless desert showdown.',
  SPIRIT:
    'A disgraced, hot-tempered police officer is reinstated for one last off-the-books assignment to crack a syndicate that even the law fears. Unpredictable, fearless, and haunted by his past, he plays by his own rules to bring down the empire.',
  Thunderbolts:
    'A disillusioned team of antiheroes—Yelena Belova, Bucky Barnes, Red Guardian, and Ghost—are coerced into a covert mission no regular hero would take. Trapped in a deadly conspiracy, this dysfunctional crew must learn to trust one another or perish.',
  'Vision Quest':
    'Reconstructed without his original memories, the white Vision embarks on a solitary journey across the globe to rediscover his humanity and purpose. Along the way, echoes of his past force him to confront what truly defines a soul.',
  'Aashiqui 2':
    'A fading singing sensation whose career is spiraling downward discovers a raw, extraordinary talent in a small-town bar singer. As he helps her rise to stardom, their passionate love story is tested by his inner demons and self-destructive pride.',
  'Avengers: Endgame':
    'Adrift in a shattered universe after Thanos erased half of all life, the surviving Avengers assemble one last time for a daring heist through time. Facing impossible odds and heartbreaking sacrifices, they fight to undo the snap and restore the world.',
  'Dhadak 2':
    'Two college students from starkly different social backgrounds fall deeply in love despite deep-rooted prejudices around them. When family hostility and societal pressure threaten to tear them apart, they must fight fiercely for their dignity and future.',
  'Harry Potter and the Deathly Hallows: Part 2':
    'As the final battle for the wizarding world erupts at Hogwarts, Harry, Ron, and Hermione race to destroy Lord Voldemort’s remaining Horcruxes. With allies falling and secrets from the past revealed, Harry must make the ultimate stand to end the Dark Lord forever.',
  "Harry Potter and the Sorcerer's Stone":
    'On his eleventh birthday, an orphaned boy living with his cruel relatives discovers he is a wizard and is invited to Hogwarts School of Witchcraft and Wizardry. Alongside new friends Ron and Hermione, he uncovers a magical secret guarded deep beneath the school.',
  'Kabir Singh':
    'A brilliant yet short-tempered medical student’s life unravels into self-destruction after the woman he loves is forced into an arranged marriage. Consumed by heartbreak and rage, he battles addiction and loneliness while struggling to find redemption.',
  'KGF Chapter 1':
    'Born into poverty with a fierce promise to his dying mother, a ruthless young man rises through the Mumbai underworld to become an unstoppable force. Sent to infiltrate the brutal Kolar Gold Fields, he sparks a rebellion against its tyrannical overlords.',
  'Krrish 3':
    'Now living happily with his wife and father, superhero Krrish faces his deadliest threat yet when an evil genius named Kaal unleashes a devastating virus and an army of mutants. To save humanity, Krrish must unlock strength beyond anything he has ever known.',
  Mirzapur:
    'In the lawless heartland of Purvanchal, an iron-fisted mafia don rules a thriving empire of guns and fear until two ambitious brothers cross his path. What begins as a clash of egos escalates into a ruthless war for the throne of Mirzapur.',
  'Prahaar: The Untold Story of Ujjwal Nikam':
    'Inspired by the life of India’s fearless special public prosecutor, a determined lawyer takes on the most dangerous terror and criminal conspiracies in court. Armed with sharp wit and unwavering resolve, he fights relentlessly to deliver justice.',
  'Ra.One':
    'A video game designer creates a virtually unbeatable villain who breaks out of the digital world and hunts down his family in real life. To protect his wife and son, the game’s heroic avatar G.One is brought into the real world for an electrifying showdown.',
  Rockstar:
    'A naive Delhi college student chasing musical greatness learns that true artistry requires experiencing profound heartbreak. As he transforms into a global rock sensation, his forbidden love for a married woman pushes him toward emotional ruin.',
  Shershaah:
    'Based on the inspiring true story of Captain Vikram Batra, a spirited young man from Palampur joins the Indian Army and earns his stripes on the battlefield. During the 1999 Kargil War, his fearless leadership and supreme sacrifice turn him into an immortal hero.',
  Shiddat:
    'Headstrong and hopelessly in love, a young man crosses continents and borders without a passport just to reach the woman who captured his heart. Driven by blind devotion, his daring journey tests the limits of love, fate, and obsession.',
  'Spider-Man: No Way Home':
    'With his secret identity exposed to the world, Peter Parker turns to Doctor Strange for a spell to make everyone forget. When the spell fractures the multiverse, iconic villains and unexpected allies from alternate realities pour into New York.',
  'Street Fighter':
    'Elite martial artists and underground warriors from around the globe are drawn into a high-stakes tournament orchestrated by a ruthless crime syndicate. As rivalries ignite in the arena, they must unite their signature skills to stop global domination.',
  'Tere Ishq Mein':
    'Bound by an intense, tumultuous passion, two souls collide in a story of fierce devotion, heartbreak, and unspoken longing. As fate pulls them through emotional storms, their love refuses to fade even when everything stands against them.',
  'The Dark Knight':
    'With Gotham City’s organized crime on the ropes, a chaotic mastermind known as the Joker emerges to plunge the city into anarchy. Pushed to his moral limits, Batman must confront his greatest psychological test yet to save the soul of Gotham.',
}

/**
 * Returns the movie's real storyline when available, replacing generic
 * seed placeholders ("Now showing in theatres: ...") with a rich 3-4 line synopsis.
 */
export function getMovieStoryline(title: string, description?: string | null): string | null {
  const trimmed = description?.trim()
  if (trimmed && !PLACEHOLDER_PATTERN.test(trimmed)) {
    return trimmed
  }
  return MOVIE_STORYLINES[title] ?? trimmed ?? null
}
