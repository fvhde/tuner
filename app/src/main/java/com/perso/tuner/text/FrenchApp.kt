package com.perso.tuner.text

/** The app's state: menus, Settings, messages (ui/AppState.kt). */
internal val FR_APP: Map<String, String> = mapOf(
    // The setup form.
    "M3U playlist" to "Playlist M3U", "Paste a playlist URL. Add an XMLTV link for the guide." to "Collez l'adresse d'une playlist. Ajoutez un lien XMLTV pour le guide.",
    "Server, username and password from your provider. Guide included." to "Serveur, identifiant et mot de passe de votre fournisseur. Guide inclus.",
    "Playlist name" to "Nom de la playlist", "My playlist" to "Ma playlist", "My provider" to "Mon fournisseur",
    "Playlist URL" to "Adresse de la playlist", "Guide (XMLTV) URL · optional" to "Adresse du guide (XMLTV) · facultatif",
    "Server URL" to "Adresse du serveur", "Username" to "Identifiant", "Password" to "Mot de passe",
    "Enter the server address, like http://host:8080" to "Saisissez l'adresse du serveur, par exemple http://host:8080",
    "Enter the username and password from your provider" to "Saisissez l'identifiant et le mot de passe de votre fournisseur",
    "Enter the playlist address, starting with http:// or https://" to "Saisissez l'adresse de la playlist, commençant par http:// ou https://",
    "The guide address must start with http:// or https://" to "L'adresse du guide doit commencer par http:// ou https://",
    "Playlist added" to "Playlist ajoutée",
    // Folders and channel numbers.
    "All channels" to "Toutes les chaînes", "Folder" to "Dossier",
    "Movies and series couldn't be loaded: %s" to "Films et séries non chargés : %s",
    "No match yet" to "Aucune chaîne à ce numéro", "No channel %s in this playlist" to "Pas de chaîne %s dans cette playlist",
    "Saved to %s" to "Ajouté à %s", "Removed from %s" to "Retiré de %s", "My folder %d" to "Mon dossier %d", "Created %s" to "%s créé",
    // The playback bar and its "More" panel.
    "Match" to "Match", "Subtitles off" to "Sans sous-titres", "Audio" to "Audio", "button|Save" to "Ajouter",
    "Playback info" to "Infos de lecture", "Other scores" to "Autres scores",
    "◀ ▶  Move the sound until lips and voices agree      OK  Back to none" to "◀ ▶  Décalez le son jusqu'à ce qu'il suive les lèvres      OK  Remettre à zéro",
    "OK  Hide what is playing and how: format, decoder, bitrate" to "OK  Masquer ce qui est lu et comment : format, décodeur, débit",
    "OK  Show what is playing and how: format, decoder, bitrate" to "OK  Afficher ce qui est lu et comment : format, décodeur, débit",
    "OK  The other matches of the day, over the picture" to "OK  Les autres matchs du jour, par-dessus l'image",
    "delay|None" to "Aucun", "%d ms later" to "%d ms plus tard", "%d ms earlier" to "%d ms plus tôt",
    "No match listed today" to "Aucun match aujourd'hui", "The scores will be there in a moment" to "Les scores arrivent dans un instant", "No other match today" to "Pas d'autre match aujourd'hui",
    "Retry" to "Réessayer", "Try the %s stream" to "Essayer le flux %s", "other format" to "autre format",
    "This channel has no stream address" to "Cette chaîne n'a pas d'adresse de flux",
    "No subtitles on this channel" to "Pas de sous-titres sur cette chaîne", "No other audio track on this channel" to "Pas d'autre piste audio sur cette chaîne",
    // Picture shape, night sound, close to live.
    "Picture" to "Image", "As sent" to "D'origine", "Fill the screen" to "Plein écran", "Zoom" to "Zoom", "16:9" to "16:9", "4:3" to "4:3",
    "◀ ▶  The picture's shape, remembered for this channel" to "◀ ▶  Le format de l'image, mémorisé pour cette chaîne",
    "Night sound" to "Son de nuit", "OK  Voices lifted, loud passages held down" to "OK  Voix renforcées, passages forts atténués",
    "Lifts voices and holds loud passages down: for late evenings, and films whose dialogue is too quiet." to
        "Renforce les voix et atténue les passages forts : pour le soir, et les films aux dialogues trop faibles.",
    "Close to live" to "Proche du direct",
    "Live TV plays slightly faster for a minute after a channel opens, then stays about 4 s behind the provider instead of 15." to
        "Le direct est lu un peu plus vite après l'ouverture d'une chaîne, puis reste à 4 s du fournisseur au lieu de 15.",
    "catching up with live" to "rattrape le direct",
    "Matches shown as" to "Affichage des matchs", "Cards" to "Cartes", "List" to "Liste",
    "Cards put a featured match first, then a row for each day; the list is one line per match with its channels beside it." to
        "Les cartes mettent un match à l'affiche puis une rangée par jour ; la liste montre une ligne par match avec ses chaînes à côté.",
    // Football: the hub's day headings, following a club, reminders, goals.
    "TODAY · %s" to "AUJOURD'HUI · %s", "TOMORROW · %s" to "DEMAIN · %s", "YESTERDAY · RESULTS" to "HIER · RÉSULTATS",
    "Following %s: its matches come first" to "Vous suivez %s : ses matchs passent en premier", "No longer following %s" to "Vous ne suivez plus %s",
    "Being played now" to "En cours",
    "Reminder set: 5 min before %s – %s" to "Rappel activé : 5 min avant %s – %s", "No reminder for %s – %s" to "Pas de rappel pour %s – %s",
    "No match listed to remind of" to "Aucun match à rappeler", "GOAL %s" to "BUT %s",
    "Second guide removed" to "Second guide retiré", "Second guide set · it fills in as you browse" to "Second guide défini · il se remplit au fil de la navigation",
    // Search.
    "CHANNEL" to "CHAÎNE",
    // Settings › Playlist.
    "%d movie" to "%d film", "%d movies" to "%d films", "%d series" to "%d séries", "loading movies and series…" to "chargement des films et séries…",
    "Update now" to "Mettre à jour maintenant", "Last update %s" to "Dernière mise à jour : %s", "never" to "jamais",
    "Update automatically" to "Mise à jour automatique",
    "Channels, movies and series, once a day in the background while Tuner is open" to "Chaînes, films et séries, une fois par jour en arrière-plan quand Tuner est ouvert",
    "Second guide" to "Second guide",
    "A public XMLTV guide of your choice, for the channels your provider has no programmes for" to "Un guide XMLTV public de votre choix, pour les chaînes dont votre fournisseur n'a pas les programmes",
    "The address of an XMLTV file (.xml or .xml.gz). Leave empty for none." to "L'adresse d'un fichier XMLTV (.xml ou .xml.gz). Laissez vide pour aucun.",
    "Replace playlist" to "Remplacer la playlist", "Sign in to another provider. Your folders are kept." to "Connectez-vous à un autre fournisseur. Vos dossiers sont conservés.",
    "Updating playlist…" to "Mise à jour de la playlist…", "Playlist updated" to "Playlist mise à jour", "Update failed" to "Échec de la mise à jour",
    // Settings › Folders.
    "Show all folders" to "Afficher tous les dossiers", "%d provider folder" to "%d dossier du fournisseur", "%d provider folders" to "%d dossiers du fournisseur",
    "Hide all folders" to "Masquer tous les dossiers", "Then switch on only the ones you watch" to "Puis n'activez que ceux que vous regardez",
    "hidden from guide, channels and switcher" to "masqué dans le guide, les chaînes et le zapping", "visible" to "visible",
    // Settings › Playback.
    "Sound language" to "Langue audio", "Chosen when a channel, movie or episode comes in several languages" to "Choisie quand une chaîne, un film ou un épisode existe en plusieurs langues",
    "Subtitles" to "Sous-titres",
    "On by themselves only when the sound is in another language (original versions)" to "Activés d'eux-mêmes seulement quand le son est dans une autre langue (versions originales)",
    "Always on in %s when a video has them" to "Toujours activés en %s quand une vidéo en a",
    "Never on by themselves; the player's button still works" to "Jamais activés d'eux-mêmes ; le bouton du lecteur reste disponible",
    "Auto" to "Auto", "subtitles|Always" to "Toujours", "subtitles|Off" to "Jamais",
    "Start on last channel" to "Démarrer sur la dernière chaîne", "Open the last watched channel at launch" to "Ouvre la dernière chaîne regardée au lancement",
    "Stream format" to "Format du flux",
    "MPEG-TS works with most providers. Try HLS if channels stutter or don't open." to "MPEG-TS convient à la plupart des fournisseurs. Essayez HLS si les chaînes saccadent ou ne s'ouvrent pas.",
    "Match the screen to the video" to "Accorder l'écran à la vidéo",
    "This screen only runs at %s Hz: there is nothing to switch to" to "Cet écran ne fonctionne qu'à %s Hz : il n'y a rien à changer",
    "The screen takes the rhythm of what plays (50 Hz for French TV, 24 Hz for films). This screen offers %s Hz." to
        "L'écran suit le rythme de la vidéo (50 Hz pour la TV française, 24 Hz pour les films). Cet écran propose %s Hz.",
    "For lips and voices out of step. Set it while watching, from the last button of the player's bar. OK here resets it." to
        "Quand les voix ne suivent pas les lèvres. Se règle pendant la lecture, dernier bouton de la barre. OK ici : zéro.",
    // Settings › Football.
    "API-Football key" to "Clé API-Football",
    "Your own free key from api-football.com: fixtures, scores, line-ups and match stats" to "Votre clé gratuite api-football.com : matchs, scores, compositions et stats",
    "key|Set" to "Définie", "key|Not set" to "Non définie",
    "Paste or type the key from your API-Football dashboard" to "Collez ou saisissez la clé de votre tableau de bord API-Football",
    "football-data.org key" to "Clé football-data.org",
    "A second free key with no daily limit: league tables, top scorers, and scores and results for five leagues and the Champions League" to
        "Une seconde clé gratuite, sans limite par jour : classements, buteurs, scores et résultats de cinq championnats et de la Ligue des champions",
    "Paste or type the token from football-data.org's e-mail" to "Collez ou saisissez le jeton reçu par e-mail de football-data.org",
    "Data delay" to "Retard des données",
    "Holds match data back so a goal isn't announced before your stream shows it" to "Retarde les données du match pour qu'un but ne soit pas annoncé avant que votre flux le montre",
    "Goal alerts" to "Alertes de but",
    "No alert when another followed match scores" to "Pas d'alerte quand il y a but dans un autre match suivi",
    "Other matches' goals are announced while you watch a followed match (one call every 10 minutes)" to
        "Les buts des autres matchs sont annoncés pendant que vous regardez un match suivi (un appel toutes les 10 minutes)",
    "Other matches' goals are announced whenever live TV is on (one call every 10 minutes while matches are played)" to
        "Les buts des autres matchs sont annoncés dès qu'une chaîne est à l'écran (un appel toutes les 10 minutes pendant les matchs)",
    "alerts|Off" to "Désactivées", "During a match" to "Pendant un match", "alerts|Always" to "Toujours",
    "Calls left today" to "Appels restants aujourd'hui",
    "Of the free plan's 100 a day. Tuner keeps what it has read and only asks again while a match is played and you are looking." to
        "Sur les 100 par jour de l'offre gratuite. Tuner garde ce qu'il a lu et ne redemande que pendant un match, quand vous regardez.",
    "Tuner's calls today: %s" to "Appels de Tuner aujourd'hui : %s",
    "Match reminders" to "Rappels de match",
    "A prompt 5 minutes before your teams' matches, and before those you mark in Football" to "Un rappel 5 minutes avant les matchs de vos équipes, et avant ceux que vous marquez dans Football",
    "A prompt 5 minutes before the matches you mark in Football: ▶ on a match, then Remind me" to "Un rappel 5 minutes avant les matchs que vous marquez dans Football : ▶ sur un match, puis Rappel au coup d'envoi",
    "My teams" to "Mes équipes", "Marked only" to "Marqués seulement",
    "Favourite teams" to "Équipes favorites",
    "None yet. In Football, press OK on a team in Tables; or ▶ on a match, then ▲ to reach its two teams." to
        "Aucune pour l'instant. Dans Football : OK sur une équipe dans Classements ; ou ▶ sur un match, puis ▲ pour ses deux équipes.",
    "Their matches come first in Football and on Home. OK on a team below stops following it." to "Leurs matchs passent en premier dans Football et à l'accueil. OK sur une équipe ci-dessous pour ne plus la suivre.",
    "OK to stop following" to "OK pour ne plus la suivre",
    // Settings › Appearance.
    "Language" to "Langue", "The language of Tuner's own screens. Automatic follows the TV's language." to "La langue des écrans de Tuner. Automatique suit la langue du téléviseur.",
    "Background" to "Arrière-plan",
    "Two soft glows in opposite corners" to "Deux halos doux dans des coins opposés", "Four neighbouring colours, one in each corner" to "Quatre couleurs voisines, une dans chaque coin",
    "One colour sliding into the dark, corner to corner" to "Une couleur qui glisse vers le sombre, d'un coin à l'autre",
    "Dark above, light rising from the bottom" to "Sombre en haut, la lumière monte du bas", "One flat dark colour" to "Une couleur sombre unie",
    "Plain black: the lightest, and the kindest to an OLED screen" to "Noir uni : le plus léger, et le plus doux pour un écran OLED",
    "Shown wherever no picture plays." to "Affiché partout où aucune image n'est lue.",
    "Background colour" to "Couleur d'arrière-plan",
    "Automatic takes the colours of what is in focus (a match's two clubs, a poster), or pick one for every screen" to
        "Automatique prend les couleurs de la sélection (les clubs d'un match, une affiche) ; ou choisissez-en une pour tout",
    "Panel style" to "Style des panneaux",
    "Glass takes the light and colour of what is behind it; dark glass is easier to read over a bright picture; solid is the lightest for the TV." to
        "Le verre prend la lumière et la couleur de ce qui est derrière ; le verre sombre se lit mieux sur une image claire ; opaque est le plus léger.",
    "Dark glass" to "Verre sombre",
    "Glass" to "Verre", "Solid" to "Opaque",
    "Glass blur" to "Flou du verre", "How much the picture behind a panel is blurred" to "L'intensité du flou de l'image derrière un panneau",
    "Light" to "Léger", "Medium" to "Moyen", "Strong" to "Fort",
    "Motion" to "Animations", "The background drifts slowly and LIVE badges breathe. Off is the lightest for the TV." to "L'arrière-plan dérive lentement et les badges DIRECT respirent. Désactivé, c'est plus léger pour le téléviseur.",
    "Show clock" to "Afficher l'heure", "Top-right corner" to "En haut à droite",
    // Settings › About.
    "Version" to "Version", "Tuner for Android TV" to "Tuner pour Android TV", "Device" to "Appareil",
    "Check for updates" to "Rechercher une mise à jour",
    "New versions come from the project's GitHub releases" to "Les nouvelles versions viennent des publications GitHub du projet",
    "This is the latest version · checked at %s" to "C'est la dernière version · vérifié à %s",
    "Looking for a new version…" to "Recherche d'une nouvelle version…", "Tuner is up to date" to "Tuner est à jour",
    "GitHub didn't answer. Try again in a moment." to "GitHub n'a pas répondu. Réessayez dans un instant.",
    "Install version %s" to "Installer la version %s", "Downloads it, then Android asks you to confirm" to "Elle est téléchargée, puis Android vous demande de confirmer",
    "Downloading version %s" to "Téléchargement de la version %s", "The installer opens when it is done" to "L'installation s'ouvre une fois terminé",
    "Allow Tuner to install updates" to "Autoriser Tuner à installer les mises à jour",
    "Android asks this once: switch Tuner on in the screen that opens, then come back" to "Android le demande une seule fois : activez Tuner dans l'écran qui s'ouvre, puis revenez",
    "Try the update again" to "Réessayer la mise à jour", "Version %s didn't download: %s" to "La version %s n'a pas été téléchargée : %s",
    "Tuner %s is out  ·  Settings › About to install it" to "Tuner %s est disponible  ·  Paramètres › À propos pour l'installer",
)
