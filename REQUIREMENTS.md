# Requirements

A living list of what Thunderclap should do. Nothing here is assigned to a
version yet.

## Foundation

- Thunderclap is a home launcher for the AYN Thor, on both screens.
- The user decides what the second screen does. Apps that use both screens get
  both; otherwise a second app can run there.

## Features

### ROM discovery and smart folders

- Find ROMs on the device.
- Group them automatically into a smart folder per console.

### Metadata and artwork

- Scrape game metadata.
- Scrape artwork, including hero art.

### RomM integration

- Connect to the user's [RomM](https://romm.app) server.

### RetroAchievements integration

- Connect to the user's [RetroAchievements](https://retroachievements.org)
  account.

### Offline RetroAchievements proxy

- Built into Thunderclap, so achievements keep working without a connection.

## Open questions

- **Discovery:** does the user pick ROM folders, or do we scan all storage? How
  do we recognize the console: folder name, file extension, or file hash?
- **Smart folders:** only per console, or also favorites, recently played and
  custom rules?
- **Scraping:** which sources, and does RomM's metadata take priority when a
  server is connected?
- **RomM:** browse and download only, or also sync saves, states and play time?
- **RetroAchievements:** what do we show, and on which screen?
- **Offline proxy:** which emulators can be pointed at a proxy? What do
  RetroAchievements' rules allow for offline unlocks, especially in hardcore
  mode?
