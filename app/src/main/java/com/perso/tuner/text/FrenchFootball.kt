package com.perso.tuner.text

/** Football: the hub, a match's panel, and what the data layer says (ui/FootballUi.kt, data/Football.kt). */
internal val FR_FOOTBALL: Map<String, String> = mapOf(
    // Without a key.
    "Football needs a data key" to "Le football a besoin d'une clé de données",
    "Fixtures, scores, line-ups and match statistics come from API-Football. Its free plan (100 requests a day) is enough for one viewer. Create an account on api-football.com, copy the key from your dashboard, and enter it in Settings › Football." to
        "Matchs, scores, compositions et statistiques viennent d'API-Football. Son offre gratuite (100 requêtes par jour) suffit pour un spectateur. Créez un compte sur api-football.com, copiez la clé depuis votre tableau de bord et saisissez-la dans Paramètres › Football.",
    "Tuner then finds, in your own guide, which of your channels shows each match." to "Tuner trouve ensuite, dans votre propre guide, laquelle de vos chaînes diffuse chaque match.",
    "Tables and top scorers come from football-data.org, with a second free key (five leagues and the Champions League). Enter it in Settings › Football › football-data.org key." to
        "Classements et buteurs viennent de football-data.org, avec une seconde clé gratuite (cinq championnats et la Ligue des champions). Saisissez-la dans Paramètres › Football › Clé football-data.org.",
    // The hub: its header and the list of matches.
    "Loading fixtures…" to "Chargement des matchs…", "Fixtures couldn't be loaded." to "Impossible de charger les matchs.",
    "No match today or tomorrow in the competitions you follow." to "Aucun match aujourd'hui ni demain dans les compétitions suivies.",
    "OK  Stop following %s" to "OK  Ne plus suivre %s", "OK  Follow %s" to "OK  Suivre %s",
    // A match's menu, beside the list.
    "Announced on %s" to "Annoncé sur %s", "NOT FOUND AMONG YOUR CHANNELS" to "INTROUVABLE PARMI VOS CHAÎNES", "ON YOUR CHANNELS" to "SUR VOS CHAÎNES",
    "No channel of yours carries that name, and none lists this match in its guide around kick-off." to
        "Aucune de vos chaînes ne porte ce nom, et aucune n'annonce ce match dans son guide autour du coup d'envoi.",
    "Line-ups, events and stats" to "Compositions, résumé et stats", "Remind me at kick-off" to "Rappel au coup d'envoi",
    "OK  Details      ▶  Reminder, teams" to "OK  Détails      ▶  Rappel, équipes",
    "OK  Watch      ▶  Channels, reminder, teams" to "OK  Regarder      ▶  Chaînes, rappel, équipes",
    "OK  Choose      ▲  Teams, then reminder      ◀  Matches" to "OK  Choisir      ▲  Équipes, puis rappel      ◀  Matchs",
    "OK  Choose      ▶  Details      ◀  Matches" to "OK  Choisir      ▶  Détails      ◀  Matchs",
    // Tables and scorers: played, won, drawn, lost.
    "TEAM" to "ÉQUIPE", "table|P" to "J", "table|W" to "G", "table|D" to "N", "table|L" to "P", "GOALS" to "BUTS", "PTS" to "PTS",
    "PLAYER" to "JOUEUR", "CLUB" to "CLUB", "ASSISTS" to "PASSES D.", "PENS" to "PEN.", "PLAYED" to "JOUÉS",
    "Loading the table…" to "Chargement du classement…", "Loading the scorers…" to "Chargement des buteurs…",
    // The matches as cards.
    "All" to "Tout", "No match is being played right now." to "Aucun match en cours pour l'instant.",
    "OK  Watch      Hold OK  Channels, reminder, teams" to "OK  Regarder      OK maintenu  Chaînes, rappel, équipes",
    "on %s" to "sur %s", "channel to be confirmed" to "chaîne à confirmer", "%d d %d h" to "%d j %d h",
    // A followed team's page.
    "COMING UP" to "À VENIR", "RESULTS" to "RÉSULTATS", "%s · %s place · %d pts" to "%s · %s place · %d pts",
    "Loading its matches…" to "Chargement de ses matchs…", "No match of this team in the weeks around today." to "Aucun match de cette équipe dans les semaines autour d'aujourd'hui.",
    "A team's page comes from football-data.org, with a second free key. Enter it in Settings › Football › football-data.org key." to
        "La page d'une équipe vient de football-data.org, avec une seconde clé gratuite. Saisissez-la dans Paramètres › Football › Clé football-data.org.",
    "No team followed yet. Press OK on a team in Tables; or ▶ on a match, then ▲ to reach its two teams." to
        "Aucune équipe suivie. OK sur une équipe dans Classements ; ou ▶ sur un match, puis ▲ pour ses deux équipes.",
    "Looking for %s in the league tables…" to "Recherche de %s dans les classements…",
    "%s is in none of the leagues the scores service follows, so it has no page here." to "%s n'est dans aucun des championnats suivis par le service de scores : pas de page ici.",
    // The reminder of a match about to start.
    "Started at %s" to "Commencé à %s", "Kick-off at %s" to "Coup d'envoi à %s", "On %s" to "Sur %s", "Not found among your channels" to "Introuvable parmi vos chaînes",
    "Watch" to "Regarder", "Open" to "Ouvrir", "Dismiss" to "Ignorer",
    // The clock of a match (the minute apart).
    "HT" to "MT", "FT" to "Fin", "AET" to "a.p.", "Pens" to "t.a.b.", "Break" to "Pause",
    "Postponed" to "Reporté", "Cancelled" to "Annulé", "Abandoned" to "Arrêté", "Stopped" to "Interrompu",
    // Rounds, as the two data services name them.
    "Matchday %s" to "Journée %s", "League Stage - %s" to "Phase de ligue - J%s", "Group Stage - %s" to "Phase de groupes - J%s", "Group %s - %s" to "Groupe %s - J%s",
    "Round of 32" to "16es de finale", "Round of 16" to "8es de finale", "8th Finals" to "8es de finale", "Quarter-finals" to "Quarts de finale", "Semi-finals" to "Demi-finales", "Final" to "Finale",
    "Knockout Round Play-offs" to "Barrages", "Play-offs" to "Barrages", "3rd Place Final" to "Match pour la 3e place", "Relegation Round" to "Barrage de relégation",
    "Preliminary Round" to "Tour préliminaire", "1st Round" to "1er tour", "2nd Round" to "2e tour", "3rd Round" to "3e tour",
    "1st Qualifying Round" to "1er tour de qualification", "2nd Qualifying Round" to "2e tour de qualification", "3rd Qualifying Round" to "3e tour de qualification",
    // The match in the playback bar.
    "POSSESSION" to "POSSESSION", "SHOTS" to "TIRS", "ON TARGET" to "CADRÉS", "XG" to "XG", "CORNERS" to "CORNERS",
    "Score only until %s" to "Score seul jusqu'à %s", "Figures on their way · Match for everything" to "Stats à venir · Match pour tout voir",
    "Line-ups and form under Match" to "Compositions et forme dans Match",
    "RERUN" to "REDIFFUSION", "Played %s · score and figures under Match" to "Joué %s · score et statistiques dans Match",
    // The match panel: what it says while there is nothing to show.
    "Loading the match…" to "Chargement du match…",
    "Only the score is known for now: today's free calls to API-Football are used up, and the score comes from football-data.org. Line-ups, events and statistics are back at %s." to
        "Seul le score est connu pour l'instant : les appels gratuits du jour à API-Football sont épuisés, et le score vient de football-data.org. Compositions, faits de jeu et statistiques reviennent à %s.",
    "Only the score is known for now: today's free calls to API-Football are used up. Line-ups, events and statistics are back at %s." to
        "Seul le score est connu pour l'instant : les appels gratuits du jour à API-Football sont épuisés. Compositions, faits de jeu et statistiques reviennent à %s.",
    "Only the score is known for this match so far. Its line-ups, events and statistics will follow." to
        "Seul le score de ce match est connu pour l'instant. Compositions, faits de jeu et statistiques suivront.",
    "Catching up with your stream: the data is held back %d s so it can't run ahead of the picture. About %d s to go." to
        "Synchronisation avec votre flux : les données sont retenues %d s pour ne pas devancer l'image. Encore %d s environ.",
    "Nothing to report yet." to "Rien à signaler pour l'instant.",
    "Kick-off at %s. Line-ups usually arrive 30 to 60 minutes before." to "Coup d'envoi à %s. Les compositions arrivent en général 30 à 60 minutes avant.",
    "No statistics for this match yet." to "Pas encore de statistiques pour ce match.",
    "No player ratings for this match yet." to "Pas encore de notes des joueurs pour ce match.",
    "Player ratings come in once the match is under way." to "Les notes des joueurs arrivent une fois le match commencé.",
    "Line-ups aren't out yet. They usually arrive 30 to 60 minutes before kick-off." to
        "Les compositions ne sont pas encore connues. Elles arrivent en général 30 à 60 minutes avant le coup d'envoi.",
    "▶ on the picture opens this panel" to "▶ sur l'image ouvre ce panneau", "goals held back %d s" to "buts retenus %d s",
    "◀ ▶  Other matches      ▼  Its tabs      Back  Close" to "◀ ▶  Autres matchs      ▼  Ses onglets      Retour  Fermer",
    "◀ ▶  Tabs      ▲ ▼  Scroll      ▲ at the top  Other matches" to "◀ ▶  Onglets      ▲ ▼  Défiler      ▲ en haut  Autres matchs",
    "◀ ▶  Tabs      ▲ ▼  Scroll      Back  Close" to "◀ ▶  Onglets      ▲ ▼  Défiler      Retour  Fermer",
    // Events: goals, substitutions, and the cards and video reviews as the data service words them.
    "(own goal)" to "(c.s.c.)", "— penalty missed" to "— penalty manqué", "(pen.)" to "(pen.)", "· assist %s" to "· passe de %s", "substitution|%s for %s" to "%s remplace %s",
    "Yellow Card" to "Carton jaune", "Red Card" to "Carton rouge", "Second Yellow card" to "Second carton jaune",
    "Goal cancelled" to "But annulé", "Goal confirmed" to "But validé", "Goal Disallowed - offside" to "But refusé (hors-jeu)",
    "Goal Disallowed - handball" to "But refusé (main)", "Goal Disallowed - Foul" to "But refusé (faute)",
    "Penalty confirmed" to "Penalty confirmé", "Penalty cancelled" to "Penalty annulé", "Penalty awarded" to "Penalty accordé",
    "Card upgrade" to "Carton aggravé", "Card reviewed" to "Carton revu", "Red card cancelled" to "Carton rouge annulé",
    // Statistics, by the labels the data layer gives them.
    "Possession" to "Possession", "Expected goals (xG)" to "Buts attendus (xG)", "Shots" to "Tirs", "Shots on target" to "Tirs cadrés",
    "Shots inside the box" to "Tirs dans la surface", "Corners" to "Corners", "Fouls" to "Fautes", "Offsides" to "Hors-jeu",
    "Yellow cards" to "Cartons jaunes", "Red cards" to "Cartons rouges", "Saves" to "Arrêts", "Passes" to "Passes", "Pass accuracy" to "Passes réussies",
    // Line-ups and players: goals, assists.
    "BENCH" to "REMPLAÇANTS", "COACH" to "ENTRAÎNEUR", "%d G" to "%d B", "%d A" to "%d PD",
    "%d save" to "%d arrêt", "%d saves" to "%d arrêts", "%d shot" to "%d tir", "%d shots" to "%d tirs", "%d key pass" to "%d passe clé", "%d key passes" to "%d passes clés",
    // The Form tab: won, drawn, lost.
    "Loading the form guide…" to "Chargement de la forme…", "THIS SEASON IN THE LEAGUE" to "CETTE SAISON EN CHAMPIONNAT",
    "%d W  %d D  %d L" to "%d V  %d N  %d D", "Goals %d : %d" to "Buts %d : %d", "form|W" to "V", "form|D" to "N", "form|L" to "D",
    "LAST RESULTS, MOST RECENT ON THE RIGHT" to "DERNIERS RÉSULTATS, PLUS RÉCENT À DROITE", "HOW THEY COMPARE" to "COMPARAISON",
    "Recent form" to "Forme récente", "Attack" to "Attaque", "Defence" to "Défense", "Head-to-head" to "Face-à-face", "Overall" to "Global",
    "LAST MEETINGS" to "DERNIÈRES CONFRONTATIONS", "THE DATA SERVICE'S FORECAST" to "PRONOSTIC DU SERVICE DE DONNÉES",
    "%s %s  ·  draw %s  ·  %s %s" to "%s %s  ·  nul %s  ·  %s %s",
    // The one-field prompt.
    "%s · ↵ or Back when you are done" to "%s · ↵ ou Retour pour terminer",
    // The data layer: the guide scan, what went wrong, and where the day's calls went.
    "Reading your guide to find the channels…" to "Recherche des chaînes dans votre guide…", "the provider didn't send it" to "le fournisseur ne l'a pas envoyé", "Your guide couldn't be read (%s)" to "Impossible de lire votre guide (%s)",
    "Today's free calls to API-Football are used up. They come back at %s." to "Les appels gratuits du jour à API-Football sont épuisés. Ils reviennent à %s.",
    "Fixtures couldn't be loaded" to "Impossible de charger les matchs",
    "The football data address isn't valid" to "L'adresse des données de football n'est pas valide",
    "Can't reach the football data service" to "Service de données de football injoignable",
    "The football data service sent something unreadable (HTTP %d)" to "Le service de données de football a envoyé une réponse illisible (HTTP %d)",
    "Too many requests in a minute; try again shortly" to "Trop de requêtes en une minute ; réessayez dans un instant",
    "football-data.org answered HTTP %d" to "football-data.org a répondu HTTP %d",
    "%d day list" to "%d liste du jour", "%d day lists" to "%d listes du jour",
    "%d look at the live scores" to "%d relevé des scores en direct", "%d looks at the live scores" to "%d relevés des scores en direct",
    "%d match reading" to "%d détail de match", "%d match readings" to "%d détails de match", "%d form guide" to "%d état de forme", "%d form guides" to "%d états de forme",
    // National teams: the competitions' short names (see NATIONAL), their groups, and ESPN, where their tables and pages come from.
    "Nations League" to "Ligue des nations", "Euro qualifiers" to "Qualif. Euro", "AFCON qualifiers" to "Qualif. CAN",
    "World Cup qualifiers · Europe" to "Qualif. Coupe du monde · Europe", "World Cup qualifiers · Africa" to "Qualif. Coupe du monde · Afrique",
    "World Cup" to "Coupe du monde", "Euro" to "Euro", "AFCON" to "CAN", "Friendly" to "Match amical",
    "Group %s" to "Groupe %s", "GROUP" to "GROUPE",
    "ESPN answered HTTP %d" to "ESPN a répondu HTTP %d", "Can't reach ESPN" to "ESPN ne répond pas",
    "%s isn't in ESPN's list of national teams, so it has no page here." to "%s n'est pas dans la liste des sélections d'ESPN : pas de page pour elle ici.",
)
