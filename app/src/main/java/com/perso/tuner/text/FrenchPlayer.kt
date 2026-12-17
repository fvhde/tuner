package com.perso.tuner.text

/** The player: its bar, its lists and panels, and what it says when a stream fails (ui/Play.kt, player/TunerPlayer.kt). */
internal val FR_PLAYER = mapOf(
    "Reconnecting…" to "Reconnexion…", "Buffering…" to "Chargement…", "Connecting…" to "Connexion…", "Loading…" to "Chargement…",
    "NEXT · %s" to "ENSUITE · %s", "NEXT" to "ENSUITE",
    "Loading the guide…" to "Chargement du guide…", "No guide data for this channel" to "Pas de programme pour cette chaîne", "No guide data" to "Pas de programme",
    "MOVIE" to "FILM", "SERIES" to "SÉRIE",
    "◀▶ Skip · ▼ Buttons" to "◀▶ Avancer · ▼ Boutons", "▲ Skip through · ▼ Hide" to "▲ Parcourir · ▼ Masquer",
    "Recent" to "Récentes", "The channels you watched last" to "Les dernières chaînes regardées",
    "My folder" to "Mon dossier", "%d channel" to "%d chaîne", "%d channels" to "%d chaînes", "watching" to "en cours",
    "Nothing yet. A channel comes here when you leave it for another one. Press ◀ ▶ for a folder." to
        "Rien pour l'instant. Une chaîne arrive ici quand vous la quittez pour une autre. ◀ ▶ pour un dossier.",
    "No channels in this folder. Press ◀ ▶ for another folder." to "Aucune chaîne dans ce dossier. ◀ ▶ pour un autre dossier.",
    "OK  Switch" to "OK  Regarder", "OK  Choose      Back  Close" to "OK  Choisir      Retour  Fermer",
    "OK  Full screen      Hold OK  Close" to "OK  Plein écran      OK maintenu  Fermer",
    "Small picture size" to "Taille de la petite image", "Large takes an eighth of the screen, over a corner of it." to "En grande, elle prend un huitième de l'écran, par-dessus un de ses coins.",
    "size|Small" to "Petite", "size|Medium" to "Moyenne", "size|Large" to "Grande",
    "Small picture while browsing" to "Petite image pendant la navigation",
    "Football, films, series, search and settings: the channel goes on in a corner. OK on it brings it back full screen." to "Football, films, séries, recherche et réglages : la chaîne continue dans un coin. OK dessus la remet en grand.", "◀ ▶  Folder" to "◀ ▶  Dossier", "Back  Close" to "Retour  Fermer",
    "◀ on the picture opens this list" to "◀ sur l'image ouvre cette liste",
    // The error card.
    "This TV can't show %s" to "Ce téléviseur ne peut pas afficher %s", "this" to "cette vidéo",
    "%s isn't responding" to "%s ne répond pas", "This" to "Cette vidéo",
    "Its picture is %s, and this TV has no decoder for that. Try another version of the channel (HD, FHD)." to
        "Son image est en %s, et ce téléviseur n'a pas de décodeur pour ce format. Essayez une autre version de la chaîne (HD, FHD).",
    "Its picture is %s, and this TV has no decoder for that." to "Son image est en %s, et ce téléviseur n'a pas de décodeur pour ce format.",
    "The stream can't be opened. Tuner keeps trying." to "Le flux ne s'ouvre pas. Tuner continue d'essayer.",
    "The provider isn't sending video. Tuner keeps trying." to "Le fournisseur n'envoie pas de vidéo. Tuner continue d'essayer.",
    "The stream stopped sending" to "Le flux s'est interrompu", "The picture froze" to "L'image s'est figée",
    "The provider closed the stream" to "Le fournisseur a fermé le flux", "The connection was cut" to "La connexion a été coupée",
    "No decoder for %s" to "Pas de décodeur pour %s",
    "The provider refused this stream" to "Le fournisseur a refusé ce flux", "The provider doesn't have this stream" to "Le fournisseur n'a pas ce flux",
    "Too many connections on this account" to "Trop de connexions sur ce compte", "Provider server error" to "Erreur du serveur du fournisseur",
    "Can't connect to the provider" to "Connexion au fournisseur impossible", "The provider took too long to answer" to "Le fournisseur met trop de temps à répondre",
    "The stream is in a format Tuner can't read" to "Le flux est dans un format que Tuner ne lit pas",
    "This TV can't decode the stream (%s)" to "Ce téléviseur ne peut pas décoder le flux (%s)",
    // Tracks.
    "Audio %d" to "Audio %d", "Original version" to "Version originale", "Audio description" to "Audiodescription", "Subtitles %d" to "Sous-titres %d", "(forced)" to "(forcés)", "mono" to "mono", "stereo" to "stéréo", "unknown" to "inconnu",
    // The info panel.
    "Picture" to "Image", "%s a second" to "%s images/s", "picture|None" to "Aucune", "sound|None" to "Aucun",
    "Picture decoder" to "Décodeur image", "software" to "logiciel", "the TV's chip" to "puce du téléviseur",
    "Sound" to "Son", "Sound decoder" to "Décodeur son", "the TV itself (passed through)" to "le téléviseur (son transmis tel quel)", "Stream" to "Flux", "%s Mbit/s arriving" to "%s Mbit/s reçus",
    "Buffer" to "Tampon", "%s s in hand" to "%s s d'avance", "Dropped frames" to "Images perdues",
    "Screen" to "Écran", "in step with the video" to "au rythme de la vidéo", "not in step with the video" to "pas au rythme de la vidéo",
    "Sound delay" to "Décalage du son",
    // The other scores.
    "OTHER MATCHES" to "AUTRES MATCHS", "%d OF %d" to "%d SUR %d", "◀ ▶  More      ▼  Close" to "◀ ▶  Suite      ▼  Fermer", "▼  Close" to "▼  Fermer",
    // Catch-up: past programmes from the provider's archive.
    "Catch-up" to "Replay", "REPLAY" to "REPLAY", "%s behind live" to "%s de retard sur le direct", "1 min" to "1 min",
    "From the start" to "Depuis le début", "From kick-off" to "Depuis le coup d'envoi", "Back to live" to "Revenir au direct",
    "This programme can't be played again" to "Ce programme ne peut pas être revu",
    "Your provider's archive doesn't answer: catch-up is off" to "Les archives de votre fournisseur ne répondent pas : replay désactivé",
    "The archive doesn't reach further back" to "Les archives ne remontent pas plus loin",
    "Not answering" to "Ne répond pas", "up to %s" to "jusqu'à %s", "%d day" to "%d jour", "%d days" to "%d jours",
    "Your provider keeps no channel's past programmes" to "Votre fournisseur ne garde les programmes passés d'aucune chaîne",
    "Your provider lists past programmes but didn't send them. OK tries again." to "Votre fournisseur annonce des programmes passés mais ne les a pas envoyés. OK pour réessayer.",
    "Your provider's archive, checked the first time a past programme is played" to "Archives du fournisseur, vérifiées au premier programme passé lu",
    "From the start, a minute back, from kick-off" to "Depuis le début, une minute en arrière, depuis le coup d'envoi",
    "Catch-up will be tried again" to "Le replay sera réessayé",
    "Your provider's archive has nothing for this channel" to "Les archives de votre fournisseur sont vides pour cette chaîne",
)
