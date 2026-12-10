package com.perso.tuner.text

/** Home, Channels, Guide, Search, Settings, the setup form and the shared pieces (ui/Browse.kt, ui/SettingsSetup.kt, ui/Components.kt…). */
internal val FR_SCREENS: Map<String, String> = mapOf(
    // Home.
    "on %s" to "sur %s", "Last watched · %s %s" to "Dernière chaîne · %s %s", "%s left" to "Reste %s",
    "Pick something to watch" to "Que voulez-vous regarder ?",
    "Your channels are ready. Browse them by folder, or open the guide." to "Vos chaînes sont prêtes. Parcourez-les par dossier ou ouvrez le guide.",
    "Watch live" to "Regarder en direct", "Browse channels" to "Voir les chaînes", "Open guide" to "Ouvrir le guide",
    "Continue watching" to "Reprendre la lecture", "Movie · %s left" to "Film · reste %s", "%s · %s left" to "%s · reste %s",
    "My folders" to "Mes dossiers",
    "Hold OK on any channel to save it to a folder of your own." to "OK maintenu sur une chaîne pour l'ajouter à un dossier personnel.",
    // Channels, and the folder list it shares with the guide.
    "MY FOLDERS" to "MES DOSSIERS", "PROVIDER" to "FOURNISSEUR",
    "No channels in this folder yet. Hold OK on a channel, or open it and choose %s, to add it." to
        "Ce dossier est encore vide. Pour y ajouter une chaîne : OK maintenu sur la chaîne, ou ouvrez-la et choisissez %s.",
    "No channels in this folder." to "Aucune chaîne dans ce dossier.",
    "NOW · %s – %s" to "EN COURS · %s – %s", "Next %s" to "Ensuite %s",
    // The guide. The mark of "now" on the time line has room for the time and three letters: in French, the time alone.
    "On now · %s left" to "En cours · reste %s", "Starts in %s" to "Commence dans %s", "Earlier today" to "Déjà diffusé",
    "Loading guide for %s…" to "Chargement du guide : %s…", "Watch" to "Regarder", "◀  Folders" to "◀  Dossiers", "NOW %s" to "%s",
    "No channels in this folder. Press ◀ to pick another." to "Aucune chaîne dans ce dossier. ◀ pour en choisir un autre.",
    "Guide folder" to "Dossier du guide", "Tonight" to "Ce soir", "Tomorrow evening" to "Demain soir", "Now" to "Maintenant",
    "Opens on your last folder. Hide unused provider folders in Settings › Folders." to "S'ouvre sur le dernier dossier. Masquez les inutiles dans Paramètres › Dossiers.",
    // Settings.
    "%d of %d" to "%d sur %d",
    // Search.
    "Space" to "Espace", "Delete" to "Effacer", "Clear" to "Vider",
    "You can also type on a keyboard. ▶ moves to the results." to "Vous pouvez aussi utiliser un clavier. ▶ mène aux résultats.",
    "Results for “%s”" to "Résultats pour « %s »",
    "Type the name of a channel, a programme, a movie or a series." to "Saisissez le nom d'une chaîne, d'un programme, d'un film ou d'une série.",
    "Nothing matches. Try a channel name or a title." to "Aucun résultat. Essayez un nom de chaîne ou un titre.",
    // Search, the programmes found in the guide: when each is on, after its channel's name ("TF1 · ce soir 21:10").
    "Searching the guide…" to "Recherche dans le guide…",
    "on now" to "en cours", "tonight %s" to "ce soir %s", "today %s" to "aujourd'hui %s", "tomorrow %s" to "demain %s",
    // "tonight 00:40", said in the evening of a programme after midnight.
    "night|tonight %s" to "cette nuit %s",
    // Adding a playlist: the kind of provider, then the form.
    "Add a playlist" to "Ajouter une playlist",
    "Step 1 of 3 · How does your provider deliver channels?" to "Étape 1 sur 3 · Comment votre fournisseur donne-t-il accès aux chaînes ?",
    "Tuner plays channels from a provider you already use. It comes with no content of its own." to "Tuner lit les chaînes d'un fournisseur que vous utilisez déjà. Il ne fournit aucun contenu.",
    "Step 2 of 3 · %s" to "Étape 2 sur 3 · %s", "Provider details" to "Informations du fournisseur", "Connect" to "Se connecter",
    "Typing on a TV" to "Écrire sur un téléviseur",
    "Press OK on a field to edit it. The keyboard's ↵ key moves on to the next field." to "Sur un champ, appuyez sur OK pour le modifier. La touche ↵ du clavier passe au champ suivant.",
    "Easier: open the Google TV app on your phone, tap Remote, and type with the phone keyboard while a field is being edited." to
        "Plus simple : ouvrez l'appli Google TV sur votre téléphone, touchez Télécommande et écrivez avec son clavier pendant la modification d'un champ.",
    "Your login is stored encrypted on this TV and only ever sent to your provider." to "Vos identifiants sont chiffrés sur ce téléviseur et ne sont envoyés qu'à votre fournisseur.",
    "%s · %d of %d" to "%s · %d sur %d",
    "↵ on the keyboard for the next field · Back when you are done" to "↵ sur le clavier pour le champ suivant · Retour pour terminer",
    // Adding a playlist: the download.
    "your playlist" to "votre playlist", "Couldn't set up %s" to "Problème avec %s", "Setting up %s" to "Configuration de %s",
    "You can start watching once channels are loaded." to "Vous pourrez regarder dès que les chaînes seront chargées.",
    "Connected to provider" to "Connecté au fournisseur", "Guide (EPG)" to "Guide (EPG)", "loads per folder" to "se charge par dossier",
    "Movies & series" to "Films et séries", "couldn't be loaded" to "chargement impossible", "loading in the background" to "chargement en arrière-plan",
    "Back to details" to "Retour aux informations", "Start watching" to "Regarder",
    // Adding a channel, a film or a series to a folder.
    "Save to folder" to "Ajouter à un dossier", "%s · can be in several folders" to "%s · plusieurs dossiers possibles",
    "%d movie" to "%d film", "%d movies" to "%d films", "one|%d series" to "%d série", "%d series" to "%d séries", "Empty" to "Vide",
    "New folder" to "Nouveau dossier", "Creates a folder with this in it" to "Crée un dossier et l'y ajoute",
    "OK toggles · Back closes" to "OK : ajouter ou retirer · Retour : fermer",
)
