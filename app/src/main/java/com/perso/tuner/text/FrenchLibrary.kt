package com.perso.tuner.text

/** Movies and series, the playlist, the guide and updates (ui/Vod.kt, ui/VodScreens.kt, data/Repo.kt, data/Xtream.kt…). */
internal val FR_LIBRARY: Map<String, String> = mapOf(
    // The folder list of Movies and Series.
    "LIBRARY" to "BIBLIOTHÈQUE", "Recently added" to "Ajouts récents", "Continue watching" to "Reprendre la lecture",
    "MY FOLDERS" to "MES DOSSIERS", "PROVIDER" to "FOURNISSEUR",
    // The grid.
    "Still downloading the catalogue…" to "Téléchargement du catalogue…", "%d title" to "%d titre", "%d titles" to "%d titres",
    "The catalogue is still downloading. It will show up here in a moment." to "Le catalogue se télécharge encore. Il apparaîtra ici dans un instant.",
    "Nothing in this folder." to "Ce dossier est vide.",
    // How a provider folder is shown: the order, and the language version kept.
    "Sort" to "Trier", "Provider order" to "Ordre du fournisseur", "Best rated" to "Mieux notés", "Year" to "Année", "A–Z" to "A–Z",
    "Version" to "Version", "version|All" to "Toutes", "%d version" to "%d version", "%d versions" to "%d versions",
    // A film's page, a series' page.
    "Play" to "Lire", "Resume" to "Reprendre", "From start" to "Depuis le début", "Save" to "Ajouter",
    "Director" to "Réalisation", "Cast" to "Avec", "%s left" to "Reste %s", "%dh %sm" to "%d h %s", "More like this" to "À voir aussi",
    "%d season" to "%d saison", "%d seasons" to "%d saisons",
    "Loading episodes…" to "Chargement des épisodes…", "The provider lists no episodes for this series." to "Le fournisseur ne propose aucun épisode pour cette série.",
    "Not started" to "Pas commencé", "Watched" to "Vu",
    "This movie has no stream address" to "Ce film n'a pas d'adresse de flux", "This episode has no stream address" to "Cet épisode n'a pas d'adresse de flux",
    // The film player's buttons.
    "Subtitles off" to "Sans sous-titres", "Audio" to "Audio",
    "No subtitles in this video" to "Pas de sous-titres dans cette vidéo", "No other audio track in this video" to "Pas d'autre piste audio dans cette vidéo",
    // Names Tuner gives when the provider gives none.
    "folder|Other" to "Autres", "Unnamed" to "Sans nom", "Channel" to "Chaîne", "Channel %d" to "Chaîne %d", "Movie %d" to "Film %d", "Series %d" to "Série %d",
    "Season %d" to "Saison %d", "Specials" to "Hors-série", "Episode %d" to "Épisode %d", "No title" to "Sans titre",
    // Downloading the playlist: what the setup screen says when it fails.
    "The playlist has no live channels" to "La playlist ne contient aucune chaîne en direct", "The playlist is empty" to "La playlist est vide",
    "The playlist address isn't valid" to "L'adresse de la playlist n'est pas valide", "Can't reach the playlist (%s)" to "Impossible d'accéder à la playlist (%s)",
    "The playlist address answered with an error (HTTP %d)" to "L'adresse de la playlist a répondu par une erreur (HTTP %d)",
    "The server address isn't valid" to "L'adresse du serveur n'est pas valide", "Can't reach the server (%s)" to "Connexion au serveur impossible (%s)",
    "The provider refused this username and password (HTTP %d)" to "Le fournisseur a refusé cet identifiant et ce mot de passe (HTTP %d)",
    "The provider refused this username and password" to "Le fournisseur a refusé cet identifiant et ce mot de passe",
    "This server has no Xtream API (HTTP 404)" to "Ce serveur n'a pas d'API Xtream (HTTP 404)",
    "The provider answered with an error (HTTP %d)" to "Le fournisseur a répondu par une erreur (HTTP %d)",
    "The server answered, but not like an Xtream provider" to "Le serveur a répondu, mais pas comme un fournisseur Xtream",
    "The provider sent a list Tuner can't read" to "Le fournisseur a envoyé une liste que Tuner ne lit pas",
    "Something went wrong (%s)" to "Une erreur s'est produite (%s)",
    // Movies and series: said after "couldn't be loaded:".
    "the provider sent an empty movie list" to "le fournisseur a envoyé une liste de films vide",
    "the provider sent an empty series list" to "le fournisseur a envoyé une liste de séries vide",
    // The guide.
    "The guide couldn't be loaded (%s)" to "Le guide n'a pas pu être chargé (%s)",
    // The app's update: said after "didn't download:".
    "download failed" to "échec du téléchargement", "this device has no installer to open" to "cet appareil n'a pas d'installateur", "empty answer" to "réponse vide",
)
