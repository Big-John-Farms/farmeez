// English/Thai interface strings. Thai is the default for workers.
// Thai strings are a first draft for review by a native speaker.
import { createContext, useContext } from "react";

const en = {
  work: "Work",
  animals: "Animals",
  crops: "Crops",
  mapPlaces: "Map & places",
  placesEquipment: "Places and equipment",
  allItems: "All items",
  groupFarm: "Farm",
  groupBusiness: "Business",
  record: "Record",
  normalText: "Normal text",
  resetSize: "Normal text size", netTile: "Net this month", netWeekBad: "This week {amount} more went out than came in.",
  netMonthBad: "This month {amount} more went out than came in.", cashBelowZero: "Cash on hand is below zero. Count your cash or add missing money in.",
  moneyInOut: "Money in and out", chartDay: "Last 30 days", chartMonth: "Last 12 months", chartYear: "Last 3 years",
  soFar: "so far", noRecords: "no records", showAllEntries: "Show in the lists below", thisPeriod: "This period", periodBefore: "Period before",
  sameLastYear: "Last year", sameDays: "This period is not over yet. Earlier ones count the same number of days.",
  outByGroup: "Money out, biggest first", inByGroup: "Money in, biggest first", netByGroup: "Result: in minus out",
  moreThanBefore: "{amount} more than the period before", lessThanBefore: "{amount} less than the period before", sameAsBefore: "Same as the period before",
  noneInPeriod: "Nothing in this period.", sortBy: "Sort by", turnOrder: "Turn the order around", plannedToo: "Planned: {in} in, {out} out",
  notInGroup: "No group", period: "Period", searchNote: "Search the notes",
  textSize: "Text size",
  unitDay: "Day", unitMonth: "Month", unitYear: "Year",
  lastYearShort: "Last year", compareLastYear: "Compare with last year",
  noEarlierRecords: "no records", tapColumnHint: "Tap a column to show only that period below.",
  unitWeek: "Week", allPeriod: "All", ownDates: "Own dates", previousPeriod: "Previous period",
  nextPeriod: "Next period", clearFilters: "Clear filters", entryCount: "{n} entries",
  pageWord: "Page {n}",
  from: "From", to: "To", allEntities: "All", enterprise: "Enterprise",
  searchAll: "Search animals, crops, work",
  nothingFound: "Nothing found",
  due: "Due",
  goodMorning: "Good morning",
  goodAfternoon: "Good afternoon",
  goodEvening: "Good evening",
  workToday: "Work today",
  doneOf: "done of",
  onTime: "Nothing late",
  needsYou: "Needs you now",
  allGood: "Nothing needs you right now",
  checkFailed: "We could not check everything",
  checkFailedSub: "Something that needs you may be missing. Press Try again.",
  checkFailedShort: "Could not check — try again",
  checking: "Checking…",
  lastChecked: "Last checked {time}",
  toCheck: "To check",
  stockLow: "Running low",
  stockExpiry: "Expiry date",
  expiresInDays: "expires in {n} days",
  expiredDaysAgo: "{n} days out of date",
  useItFirst: "Use it first, or take it out.",
  holdBlocksWarning: "Treatment hold: sale, slaughter and harvest are blocked",
  canSellAfter: "not before {date}",
  expiredOn: "Expired on {date}",
  itemsWithoutPrice: "{n} items without a price",
  noMinimumSet: "no minimum set",
  stockLeft: "left",
  animalsCrops: "Animals and crops",
  itemsGrowing: "growing or kept",
  latestPhotos: "Latest photos",
  noPhotosYet: "Take a photo when you record work, and it shows here.",
  noBackup: "No backup yet",
  oldBackup: "Last backup was more than 2 days ago",
  backupWhy: "A backup saves your records if the Hub breaks",
  notKnownYet: "not known yet",
  holdPastDate: "{name}: hold {days} days past the date, please check",
  holdToday: "{name}: hold date is today, please check",
  holdNoDate: "{name}: hold with no end date, please check",
  checkHold: "Check the hold",
  pleaseCheck: "Please check",
  pleaseCheckCount: "Records waiting for your decision: {n}",
  pleaseCheckWhy: "Their money does not count until you decide.",
  reviewIntro: "These records are kept. Their money does not count until you decide.",
  reviewNone: "Nothing to check.",
  reviewManagersOnly: "Only the owner or a manager can open this page.",
  reviewHeld: "The treatment waiting time was not over when this was recorded.",
  reviewHelper: "A helper recorded this money.",
  reviewAlreadySold: "This animal already has a sale. Approve only if this record should replace it.",
  reviewSecond: "The same record was corrected twice. Approve the right one.",
  reviewOwnerEdited: "The money was already changed on the Hub. Approve only if this new amount is right.",
  reviewCountsNow: "Counted now: {amount}",
  reviewRecordedBy: "Recorded by {name}",
  reviewUnknownPerson: "unknown person",
  reviewMoneyIn: "Money in",
  reviewMoneyOut: "Money out",
  reviewApprove: "Approve",
  reviewReject: "Do not count",
  reviewApproved: "Approved. The money now counts.",
  reviewRejected: "The record is kept without money.",
  phoneQuiet: "{name}: phone not heard from for {days} days",
  phoneNeverSeen: "{name}: phone paired, nothing received yet",
  seePhones: "See the phones",
  peopleToday: "People today",
  peopleJobsToday: "{n} today",
  peopleLate: "{n} late",
  nextHarvest: "Next harvest",
  nextHarvestIn: "in {days} days",
  nextHarvestToday: "today",
  nextHarvestNone: "No harvest date yet",
  nextHarvestNoneWhy: "Add an expected harvest date to a crop or an animal.",
  moneyThisMonth: "This month",
  moneyMonthLine: "{in} in · {out} out · {net} net",
  seeAll: "See all",
  showMore: "Show more",
  showingCount: "Showing {n} of {total}",
  today_jobs: "Today's work",
  belowLimit: "below the limit",
  aboveLimit: "above the limit",
  noItemsYet: "Nothing here yet. Add the first one with a photo.",
  points: {
    ph: "pH",
    do_mg_l: "Dissolved oxygen",
    do_lost: "Oxygen sensor: no signal",
    do_falling: "Oxygen is falling fast",
    offline: "No signal",
    temp1_c: "Pond temperature",
    temp2_c: "Greenhouse air temperature",
    tds_ppm: "TDS",
    ec_us_cm: "EC",
    humidity_pct: "Greenhouse humidity",
    soil_moisture: "Soil moisture",
    tank_level_pct: "Water tank level",
    pump_on: "Pump",
    flow_lpm: "Water flow",
    solar_battery_pct: "Solar battery",
    solar_watts: "Solar power",
  } as Record<string, string>,
  alertBelow: "below",
  pendingSync: "Waiting to send (no connection)",
  tooManyTries: "Too many wrong tries. Wait a few minutes, or ask a manager.",
  savedOffline: "Saved on this phone. It will be sent when the connection is back.",
  alertAbove: "above",
  deviceOffline: "stopped reporting",
  appName: "Farmeez Hub",
  // display preferences
  display: "Display",
  theme: "Theme",
  uiMode: "Mode",
  modeDark: "Dark",
  modeLight: "Light",
  modeSystem: "Follow system",
  themeFarmeez: "Farmeez",
  themePond: "Pond blue",
  themeMango: "Mango",
  themeOrchid: "Orchid",
  themeChalk: "Black and white",
  themeFun: "Fun",
  themeSongkran: "Songkran",
  themeLoykrathong: "Loy Krathong",
  themeNightmarket: "Night market",
  themeMuaythai: "Muay Thai",
  themeFarmeezNote: "Farm green — the Farmeez default",
  themePondNote: "Deep blue water",
  themeMangoNote: "Warm golden orange",
  themeOrchidNote: "Purple and pink",
  themeChalkNote: "Strongest contrast, best in sun",
  themeFunNote: "Thai fair colors: pink, turquoise, yellow",
  themeSongkranNote: "Splashy water blue, pink and lime",
  themeLoykrathongNote: "Night plum, candle gold and lotus pink",
  themeNightmarketNote: "Neon orange and cyan on a night city",
  themeMuaythaiNote: "Ring red, gold and corner blue",
  defaultTheme: "Farm default theme",
  defaultUiMode: "Farm default mode",
  today: "Today",
  overview: "Overview",
  logs: "Logs",
  noLogs: "No activity yet",
  largeText: "Large text",
  menu: "Menu",
  minimumStock: "minimum",
  board: "TV board",
  boardTasks: "Today\'s tasks",
  boardAlerts: "Open alerts",
  boardSensors: "Sensors",
  boardHint: "← → switch panel · rotates every 20 s",
  boardOpenHint: "Open this TV with its board link: Settings · Phones · TV board",
  boardLoading: "Loading the farm…",
  boardSetupTitle: "Welcome to the TV board",
  boardSetupHint: "Add animals, crops, sensors or work in the Hub and this screen fills itself. Nothing to set up here.",
  boardNeeds: "Needs attention",
  boardAllGood: "All good right now",
  boardTodayWork: "Today's work",
  boardDoneWord: "done",
  boardLate: "Late",
  boardPowerWater: "Power and water",
  boardNextHarvest: "Next harvest",
  noHarvestSoon: "Nothing ready soon",
  boardReadyNow: "Ready now",
  daysWord: "days",
  boardAnimals: "animals",
  boardCrops: "crops",
  boardPlaces: "places",
  boardUpdatedAt: "Updated {t}",
  boardStockLeft: "left",
  boardBackupOld: "Backup is old",
  boardBackupOldWhy: "Take a new backup in Settings",
  boardConnected: "Connected",
  boardNotConnectedSince: "Not connected since {t}",
  boardPaused: "Paused",
  boardRemoteHint: "OK pause · ← → screens",
  boardAlarmDo: "Do this now:",
  boardAlarmFirstStep: "check the air is bubbling in every tank. Then check the pump switch.",
  boardAlarmPress: "Press OK on the remote to say you are going. The alarm clears only when the reading is good again.",
  boardAlarmAnswered: "Somebody is going. This line stays until the reading is good again.",
  boardAlarmCount: "Alarm {i} of {n}",
  boardCameraLive: "Live",
  boardCameraOff: "No picture",
  boardTv: "TV board",
  boardScreens: "Screens on the TV",
  boardScreenFarm: "Farm today",
  boardScreenPower: "Power and water",
  boardScreenAnimals: "Animals and crops",
  boardScreenCameras: "Cameras",
  boardScreenWork: "Work",
  boardScreenCrops: "Crops",
  boardScreenMap: "Map",
  boardMoveUp: "Move up",
  boardMoveDown: "Move down",
  boardNoCrops: "No crops yet",
  boardSeconds: "Seconds per screen",
  boardHideNames: "Hide people's names on the TV",
  boardNightDim: "Dim the TV at night",
  boardSound: "Alarm sound",
  boardLinkHint: "Make a read-only link for the TV, then open it on the TV browser.",
  makeBoardLink: "Make a TV board link",
  copyLink: "Copy link",
  copied: "Copied",
  scan: "Scan",
  items: "Items",
  tasks: "Tasks",
  map: "Map",
  calendar: "Calendar",
  sensors: "Sensors",
  settings: "Settings",
  signIn: "Sign in",
  street: "Street",
  satellite: "Satellite",
  offlineTiles: "No map tiles (offline): farm outlines still draw.",
  farmPin: "Farm",
  expectedHarvest: "Expected harvest",
  expectedBirth: "Expected birth",
  expectedButcher: "Expected butchering",
  sortFlip: "Turn the order around", sortNext: "What comes next", sortOldest: "Oldest first", allTypes: "All",
  phoneOff: "Disconnect", phoneOffSure: "Tap again to disconnect", phoneStep1: "Open Farmeez Go on the phone.", phoneStep2: "Scan this code. That is all.", phoneBrowser: "Using a web browser instead", doneThisWeek: "Done this week",
  toChoose: "Choose which change to keep", toChooseHint: "Two people changed the same record while a phone had no signal.", chooseNow: "Choose now",
  dataBackup: "Data and backup", backupSettings: "Backup settings", noBackupYet: "No backup yet", backupGood: "Your data is safe", backupFailed: "The last backup failed", backupEvery: "Every day at {h}", downloadOne: "Download one list (CSV)",
  extensionUpgradeFailed: "An add-on did not start or update properly. The farm records are safe. Restart the Hub or ask for help.",
  restore: "Restore", restoreFrom: "Go back to", restoreHint: "This brings the whole farm back to an earlier day. What you have now is saved first, so you can undo it.", restoreNext: "Check this backup",
  restoreNotSafe: "This backup did not pass the check. Nothing was changed.", restoreReady: "The backup is good. Go back to {day}? Work recorded after that will not be there.", restoredTo: "The farm is back to {day}", keepOrUndo: "Look around first. Then keep it, or undo it.", keepRestore: "Keep it", undoRestore: "Undo",
  tomorrow: "Tomorrow", dragHint: "Drag a job to another day. On a phone, hold it first.", sameTime: "Same time", moreJobs: "{n} more",
  jobMoved: "Moved to {day}", nothingNext: "Nothing planned", inDays: "in {n} days", daysLate: "{n} days late", ageYears: "{n} years old", ageMonths: "{n} months old", ageDays: "{n} days old", plantedAgo: "Planted {age} ago", spanYears: "{n} years", spanMonths: "{n} months", spanDays: "{n} days",
  kindSections: { cattle: "Cattle and buffalo", pig: "Pigs", poultry: "Poultry", fish: "Fish", goat: "Goats and sheep", otherAnimals: "Other animals", rice: "Rice and field crops", fruit: "Fruit trees", vegetable: "Vegetables and herbs", flower: "Flowers", otherCrops: "Other crops", land: "Land", water: "Water", structure: "Buildings", equipment: "Equipment", inventory: "Stock" } as Record<string, string>,
  serviceDue: "Service due",
  nothingPlanned: "Nothing planned.",
  signOut: "Sign out",
  username: "Username",
  password: "Password",
  pin: "PIN",
  enterPin: "Enter your PIN",
  pinOrPassword: "PIN or password",
  whoAreYou: "Who are you?",
  ownerLogin: "Sign in with password",
  back: "Back",
  listen: "Listen",
  save: "Save",
  cancel: "Cancel",
  add: "Add",
  edit: "Edit",
  undo: "Undo",
  archivedToast: "Item archived",
  openTasks: "Open tasks",
  photoGallery: "Photos",
  mapPosition: "Map position",
  itemCount: "items",
  farmToday: "Farm today",
  lowStock: "Low stock",
  recentWork: "Recent work",
  openAlerts: "Open alerts",
  weather: "Weather",
  weatherNow: "Now",
  boardFarm: "Farm",
  recordWork: "Record work",
  who: "Who",
  item: "Item",
  fromDate: "From",
  toDate: "To",
  edited: "edited",
  amount: "Amount",
  done: "Done",
  markDone: "Mark done",
  notes: "Notes",
  photo: "Photo",
  takePhoto: "Take photo",
  addPhoto: "Add photo",
  quantity: "Quantity",
  unit: "Unit",
  noTasks: "Nothing due. Well done!",
  overdue: "Overdue",
  dueToday: "Due today",
  late: "Late",
  upcoming: "Upcoming",
  allTasks: "All tasks",
  newTask: "New task",
  newSchedule: "Repeating task",
  repeat: "Repeat",
  daily: "Daily",
  weekly: "Weekly",
  monthly: "Monthly",
  every: "Every",
  startDate: "Start date",
  dueDate: "Due date",
  dueTime: "Time",
  assignee: "Assigned to",
  anyone: "Anyone",
  title: "Title",
  type: "Type",
  name: "Name",
  fullNameRecords: "Full name (for records)",
  nickname: "Nickname",
  nicknameHint: "Shown on Hub and Go instead of the full name.",
  nameTh: "Name (Thai)",
  area: "Area",
  areas: "Areas",
  data: "Data",
  downloadAll: "Download everything (ZIP)",
  none: "None",
  details: "Details",
  history: "History",
  addLog: "Record activity",
  printLabel: "Print QR label",
  printLabels: "Print labels",
  newItem: "New item",
  search: "Search",
  archive: "Archive",
  scanHint: "Point the camera at a QR label",
  notFound: "No item with that code",
  itemNotFound: "Item not found",
  backToItems: "Back to items",
  noPermission: "No permission",
  itemManagerOnly: "Only a manager can create or edit items.",
  condition: "Condition",
  conditionHealthy: "Healthy",
  conditionAttention: "Needs attention",
  conditionMaintenanceDue: "Maintenance due",
  workerUpdateTitle: "Update condition and notes",
  enterCode: "Or type the code",
  open: "Open",
  latest: "Latest readings",
  alerts: "Alerts",
  noAlerts: "No open alerts",
  // ── Hub feedback round 1, helper B (alerts) ──
  alertHandle: "Finish",
  alertWhatDid: "What did you do?",
  alertActions: {
    checked: "Checked",
    fixed: "Fixed",
    changed_water: "Changed water",
    cleaned_sensor: "Cleaned sensor",
    ordered: "Ordered more",
    false_alarm: "False alarm",
    not_in_use: "Sensor no longer in use: stop this alarm",
    other: "Other",
  } as Record<string, string>,
  alertNotes: "Notes: what you saw and did",
  alertHandledWaiting: "Handled, waiting for a good reading",
  alertHandledBy: "Handled by",
  alertSavedStillBad: "Saved. It is still a problem, so it stays on the list. If it does not get better, it comes back to the top.",
  alertSavedClosed: "Saved. The reading is back to normal. Alert closed.",
  alertPickOne: "Pick what you did",
  alertSince: "Since",
  alarmNobodyWatching: "Nobody is watching this place now.", alarmGoing: "I'm going now", alarmQuiet: "Quiet on this screen for 2 minutes",
  alarmSoundOff: "Sound is blocked by the browser. Tap here to turn it on.", alarmUrgent: "URGENT", alarmDoNow: "Do this now:", alarmSince: "Started {n} min ago",
  alarmOnWay: "{who} is going, since {time}", alarmHandled: "Dealt with by {who} at {time}, waiting for a good reading", alarmNoOne: "Nobody has answered yet",
  alarmCannotCheck: "Alarms cannot be checked: no contact with the Hub. Trying again.", alarmSomebody: "Somebody", alarmFailed: "Not saved: no contact with the Hub. Try again.",
  alertNoSignal: "No signal",
  alertLowStockWord: "Running low",
  alertNowReading: "Reading now",
  taskDetails: "Job details",
  taskDelete: "Delete this job",
  taskDeleted: "Job deleted",
  taskRestored: "Job is back on the list",
  taskAddItem: "Add an item",
  taskManagerOnly: "Only a manager can change or delete this job. You can finish it.",
  taskDoneView: "This job is finished. Finished work stays as it was recorded.",
  taskItemsNone: "No items linked",
  repeatTitle: "Repeating job",
  repeatNote: "Changes apply to jobs made from now on. Jobs already on the list stay as they are.",
  repeatStop: "Stop repeating",
  repeatStopNote: "No new jobs will be made. Jobs already on the list stay.",
  repeatStart: "Start repeating again",
  repeatStopped: "Stopped",
  repeatEnds: "Ends on (optional)",
  repeatEmpty: "No repeating jobs yet.",
  repeatNext: "Starts",
  repeatEdit: "Edit repeating job",
  repeatDone: "Repeating job saved. Only jobs made from now on use the new details.",
  byPerson: "By person",
  workByPerson: "Work by person view",
  workByPersonHint: "Group the Work page by worker, with a day sheet to print.",
  doneToday: "Done today",
  allPeople: "All people",
  handTo: "Hand to",
  printDaySheet: "Print day sheet",
  daySheet: "Day sheet",
  daySheetFor: "Day sheet",
  noJobsForPerson: "No jobs for this person.",
  jobsInList: "jobs",
  earlierLate: "Late",
  workSheetTitle: "Work sheet",
  workSheetDate: "Date",
  workSheetPerson: "Person",
  workSheetEmpty: "No work is due for this person.",
  tickBox: "Tick box",
  sensorGood: "Good",
  sensorWatch: "Watch",
  sensorBad: "Bad",
  sensorNoSignal: "No signal",
  sensorNoSignalSince: "No signal since {t}",
  sensorUpdatedNow: "updated just now",
  sensorUpdatedMin: "updated {n} min ago",
  sensorUpdatedHour: "updated {n} h ago",
  sensorUpdatedDay: "updated {n} d ago",
  sensorLimits: "Limits",
  sensorNoLimits: "No limits set",
  sensorTooLowBelow: "Below {v}",
  sensorTooHighAbove: "Above {v}",
  sensorLimitLow: "Low limit",
  sensorLimitHigh: "High limit",
  sensorSeverity: "When out of limits",
  sensorWarning: "Watch",
  sensorCritical: "Bad",
  sensorSaveLimits: "Save limits",
  sensorLimitsSaved: "Limits saved",
  sensorLimitsManagerOnly: "Only a manager can set limits.",
  sensorDeviceName: "Sensor name",
  sensorPlace: "Place",
  sensorNoPlace: "No place",
  sensorSaveDevice: "Save sensor name and place",
  sensorDeviceSaved: "Sensor saved",
  sensorPumpOn: "On",
  sensorPumpOff: "Off",
  sensorNoSensors: "No sensor readings yet. Run the demo sensor kit on a test Hub.",
  sensorChart24: "24 hours",
  sensorChart7: "7 days",
  sensorChart30: "30 days",
  sensorLogin: "Sensor login",
  sensorLoginHint: "Each sensor can have its own MQTT login. It can only send readings for this sensor.",
  sensorLoginExisting: "Login: {username}",
  sensorLoginReplaceNote: "Making a new login stops the old password for this sensor.",
  sensorLoginMake: "Make a login for this sensor",
  sensorLoginDone: "New login made. The password is shown only this time.",
  sensorLoginUsername: "Username",
  sensorLoginPassword: "Password",
  sensorLoginTopic: "Publishes to",
  workSheetCsv: "Download CSV",
  farmLogo: "Farm logo for reports",
  farmLogoHint: "Optional PNG or JPEG shown on report headers. Leave empty for the Farmeez wordmark only.",
  removeFarmLogo: "Remove farm logo",
  repeatStoppedNote: "No new jobs will be made. Jobs already on the list stay as they are.",
  acknowledge: "Seen",
  resolve: "Resolve",
  devices: "Devices",
  online: "Online",
  offline: "Offline",
  thresholds: "Alert limits",
  min: "Min",
  max: "Max",
  hours24: "24 h",
  days7: "7 days",
  days30: "30 days",
  farmName: "Farm name",
  farmLocation: "Farm location",
  noFarmLocation: "Set the farm location in Settings.",
  latitude: "Latitude",
  longitude: "Longitude",
  language: "Language",
  users: "People",
  addPerson: "Add person",
  role: "Role",
  owner: "Owner",
  manager: "Manager",
  worker: "Worker",
  notifications: "Notifications",
  enableNotifications: "Turn on notifications",
  testNotification: "Send test",
  notifOn: "Notifications are on for this phone",
  installHint: "On iPhone: Share → Add to Home Screen, then open Farmeez Hub from the home screen to allow notifications.",
  backups: "Backups",
  backupNow: "Back up now",
  backupFolder: "Folder (inside the backup location)",
  backupHour: "Nightly backup hour",
  backupKeep: "Copies to keep",
  lastBackup: "Last backup",
  certHint: "Install once on each phone so the app opens without warnings.",
  downloadCert: "Download certificate",
  // 
  phones: "Phones",
  addPhone: "Add phone",
  pairCode: "Pairing code",
  pairCodeHint: "Scan this code in Farmeez Go, or type it below.",
  pairNewCode: "New pairing code",
  pairMe: "Me",
  pairFingerprint: "Hub certificate fingerprint (compare if entering the address by hand)",
  pairCodeOr: "Or type this code in the app:",
  pairExpires: "Code expires",
  revoke: "Revoke",
  paired: "Paired",
  phone: "Phone",
  // 
  conflicts: "Sync conflicts",
  noConflicts: "No open conflicts",
  resolveKeepServer: "Keep server",
  resolveUseClient: "Use phone",
  conflictField: "Field",
  clientValue: "Phone value",
  serverValue: "Server value",
  freeSpace: "Free space",
  backupMount: "Backup location",
  backupStale: "Last backup is more than 48 hours old",
  lastSeen: "Last seen",
  setupTitle: "Set up your farm",
  setupIntro: "Create the owner account. You can add workers afterwards.",
  // First run wizard
  firstRunLanguage: "Language",
  firstRunLanguageHint: "Choose the language for your farm. You can change it later in Settings.",
  firstRunFarm: "Farm name and your account",
  firstRunFarmPlaceholder: "e.g. Suan Thong Farm",
  firstRunWhat: "What you farm",
  firstRunWhatHint: "Pick the species you keep. You can change them later in Settings.",
  firstRunWhatError: "Could not load the species list.",
  firstRunPeople: "People",
  firstRunPeopleHint: "Add workers and managers now, or later in Settings.",
  firstRunBackup: "Backup place",
  firstRunBackupHint: "Folder inside the backup location, for example farmeez.",
  firstRunBackupInvalid: "Use a folder name inside the backup location, for example farmeez.",
  firstRunPhone: "Connect a phone",
  firstRunPhoneHint: "After this you can show a pairing code for the Farmeez Go app, or find it again in Settings.",
  firstRunPhoneQRNote: "The code expires in 10 minutes. Open the app and tap Pair.",
  firstRunExample: "Example farm",
  firstRunExampleHint: "A small demo farm with sample animals, plants, stock and jobs, so every page has something to show.",
  addExampleFarm: "Add the example farm",
  exampleFarmAdded: "Example farm added",
  exampleFarmNote: "Labeled as example data. Removable by one button in Settings without touching real records.",
  exampleFarm: "Example farm",
  exampleFarmRemove: "Remove the example farm",
  exampleFarmRemoved: "Example farm removed; real records were not touched",
  firstRunDone: "You're ready",
  firstRunDoneHint: "Your farm is set up. Press Start to open it.",
  firstRunFixLater: "Some steps need fixing in Settings:",
  firstRunRequired: "Fill in every field marked required.",
  firstRunUsernameInvalid: "Username: 2 to 64 letters, numbers, dots, dashes or underscores.",
  firstRunAlreadySetUp: "This Hub is already set up. Sign in with the owner account.",
  firstRunSignIn: "Go to sign in",
  firstRunSkip: "Skip this step",
  firstRunSkipHint: "You can do it later in Settings.",
  firstRunNext: "Next",
  firstRunBack: "Back",
  firstRunStart: "Start",
  firstRunCreating: "Creating...",
  skipped: "Skipped",
  usesPin: "PIN sign-in",
  roleManager: "Manager",
  roleWorker: "Worker",
  backupPath: "Backup folder",
  generateQR: "Generate QR code",
  displayName: "Your name",
  create: "Create",
  // Crop plan
  cropPlan: "Crop plan",
  cropPlanDue: "Due date",
  cropPlanNoName: "Type the crop or field name first.",
  cropPlanRepeatHalf: "A repeat needs both a number of days and a last day.",
  cropPlanRepeatLow: "A repeat is at least every 2 days; a repeat of one day copies the same job.",
  cropPlanRepeatOrder: "The last repeat day cannot be before the job's day.",
  cropPlanCheckFailed: "The Hub did not accept this:",
  cropPlanOneJob: "1 job",
  cropPlanFinished: "Plan finished. {n} jobs stayed open as they are.",
  cropPlanFinishedOne: "Plan finished. 1 job stayed open as it is.",
  cropPlanStopped: "Plan stopped. Future jobs nobody started were removed.",
  cropPlanDayRange: "Day numbers must be whole numbers from 0 to 365.",
  cropPlanRepeatRange: "Repeat values must be whole numbers from 0 to 365.",
  cropPlanManyActive: "More than one plan is running; each one is shown above.",
  cropPlanWhat: "What you plant and where",
  cropPlanJobs: "Jobs and day numbers",
  cropPlanDates: "Check the dates",
  cropPlanCropName: "Crop or field name",
  cropPlanArea: "Area (optional)",
  cropPlanItem: "Item (optional)",
  cropPlanStart: "Start day",
  cropPlanJobTitle: "Job",
  cropPlanJobType: "Work type",
  cropPlanDay: "Day number",
  cropPlanRepeatEvery: "Repeat every (days)",
  cropPlanRepeatUntil: "Repeat until day",
  cropPlanAddLine: "Add another job",
  cropPlanJobCount: "{n} jobs",
  cropPlanNoJobs: "Add at least one job with words and a day number.",
  cropPlanConfirm: "Make this plan",
  cropPlanActive: "Plan in progress",
  cropPlanNextJob: "Next job",
  cropPlanJobsDone: "{done} of {total} jobs done",
  cropPlanNoOpenJobs: "No open jobs",
  cropPlanFinish: "Finish plan",
  cropPlanFinishAsk: "Finish this plan? Open jobs stay on the farm as they are.",
  cropPlanStop: "Stop plan",
  cropPlanStopAsk: "Stop this plan? Future jobs nobody started are removed; done and past work stays.",
  cropPlanEmpty: "No crop plan yet. Make one and its jobs appear on the work list.",
  cropPlanStartNew: "Make a crop plan",
  cropPlanSecond: "One plan runs at a time.",
  cropPlanBack: "Back",
  cropPlanNext: "Next",
  cropPlanStep: "Step {n} of 3",
  cropPlanDateHint: "Day {n} is {date}.",
  cropPlanManagers: "Only the owner or a manager can make a crop plan.",
  backupLockPassword: "Backup password (optional)",
  backupLockWarning: "Without this password nobody can open the backup, not even us.",
  backupLockedHint: "A locked backup needs its password before it can be restored.",
  backupLocked: "Locked",
  recoverySheet: "Recovery sheet",
  recoverySheetWhat: "Opens a printable page with the backup list, the lock warning and the restore steps. It never shows the password.",
  recoverySheetPrint: "Open printable recovery sheet",
  sensorLogins: "Sensor logins",
  sensorLoginsHint: "Each sensor can have its own MQTT login, made on the Sensors page. It can only send readings for that sensor.",
  sensorLoginsWarning: "Making a new login stops the old password for that sensor right away. Then enter the new login on the sensor.",
  sensorLoginsOpen: "Open the Sensors page",
  help: "Help",
  helpIntro: "Short guides for the ten farm jobs. They open without the internet.",
  helpAllJobs: "All help pages",
  helpOpenScreen: "Open this screen",
  helpNotFound: "Help page not found",
  helpSteps: "Steps",
  error: "Something went wrong",
  offlineBanner: "Offline: showing saved data",
  noContactHub: "No connection to the Hub. Check that it has power and Wi-Fi, then try again.",
  hubProblem: "The Hub could not finish that. Try again.",
  saved: "Saved",
  logTypes: {
    activity: "Activity",
    observation: "Observation",
    feeding: "Feeding",
    input: "Fertilizer / input",
    treatment: "Treatment",
    harvest: "Harvest",
    birth: "Birth",
    death: "Death",
    slaughter: "Slaughter",
    sale: "Sale",
    maintenance: "Maintenance",
    movement: "Movement",
  },
  assetTypes: {
    plant: "Plant",
    animal: "Animal",
    equipment: "Equipment",
    structure: "Building",
    land: "Land",
    water: "Water",
    group: "Group",
    inventory: "Inventory",
  },
  // ---- helper A: work symbols and calendar views ----
  workKinds: {
    feeding: "Feeding",
    planting: "Planting",
    watering: "Watering",
    fertilizer: "Fertilizer",
    treatment: "Medicine",
    pruning: "Pruning", harvest: "Harvest",
    birth: "Birth",
    death: "Death",
    butchering: "Butchering",
    sale: "Sale",
    maintenance: "Repair",
    movement: "Moving",
    check: "Check",
    general: "Other work",
  } as Record<"feeding" | "planting" | "watering" | "fertilizer" | "treatment" | "pruning" | "harvest" | "birth" | "death" | "butchering" | "sale" | "maintenance" | "movement" | "check" | "general", string>,
  symbolsMeaning: "What the symbols mean",
  symbolPlanned: "Planned date (dashed)",
  calDay: "Day",
  calWeek: "Week",
  calMonth: "Month",
  calPrev: "Back",
  calNext: "Next",
  anyTime: "Any time",
  addWorkForDay: "Add work for this day",
  lateMark: "Late",
  doneMark: "Done",
  moreWork: "more",
  workThisDay: "Work this day",
  nothingThisDay: "Nothing planned this day",
  openDay: "Open day",
  c2Summary: "Summary",
  c2Health: "Health",
  c2Documents: "Documents",
  c2Money: "Money",
  c2Photos: "Photos",
  c2State: "State",
  c2Active: "In use",
  c2Archived: "Archived",
  c2NextJob: "Next job",
  c2NoNextJob: "No open jobs",
  c2Label: "Label",
  c2NothingHere: "Nothing here yet",
  c2NoDocuments: "No documents yet",
  c2NoPhotos: "No photos yet",
  c2NoHistory: "No work recorded yet",
  c2LastWork: "Last done",
  c2Added: "Added",
  dtPage: "Page",
  farmSettings: "Farm",
  on: "On",
  off: "Off",
  addArea: "Add area",
  noData: "No data yet",
  featureSwitchesLabel: "Features",
  careTitle: "Care card",
  careDraft: "Draft, not checked by an expert",
  careSource: "Source: Farmeez species list",
  careFeed: "Food and fertilizer",
  careWater: "Water",
  careSpace: "Space",
  careTemp: "Temperature",
  careDaysHarvest: "Days to harvest",
  careDaysBirth: "Days to birth",
  careWarnings: "Watch for",
  careNoInfo: "No care info for this species yet.",
  careMedicine: "No medicine doses here. Ask your vet or farm officer.",
  whereIsIt: "Where is it",
  noPlace: "No place set yet",
  setPlace: "Set place",
  row: "Row",
  treeNo: "Tree no.",
  plotView: "Plot view",
  findTree: "Find by name, code or tree no.",
  treeNotFound: "Not found in this plot",
  openMap: "Open map",
  farmSketch: "Farm sketch",
  position: "Position",
  north: "N",
  locatorLoadError: "Could not load the farm items",
  retry: "Try again",
  featureSwitches: "Page extras",
  careCardSwitch: "Show care card",
  treeFinderSwitch: "Row and tree finder",
  featureHint: "Farm-wide switches for the care card, the plant row/tree plot view and the By person work view.",
  // Money and helpers.
  money: "Money",
  cashOnHand: "Cash on hand",
  thisWeek: "This week",
  nextWeek: "Next week",
  forecast: "Month-end forecast",
  moneyByGroup: "Money by group",
  csv: "CSV",
  moneySix: "Money, last 6 months",
  showNumbers: "Show the numbers",
  moneyEntries: "Money entries",
  addEntry: "Add money entry",
  countCash: "Count your cash",
  countNow: "Record cash count",
  countedCash: "Counted cash",
  entryRemoved: "Money entry removed",
  direction: "Direction",
  in: "Money in",
  out: "Money out",
  day: "Day",
  category: "Category",
  note: "Note",
  remove: "Remove",
  people: "People",
  addHelper: "Add helper",
  resetPin: "Reset PIN",
  newPin: "New PIN",
  pinHint: "6 digits",
  pinChanged: "PIN changed",
  myAccount: "My account",
  account: "Account",
  active: "Active",
  inactive: "Inactive",
  noHelpers: "No helpers yet",
  fields: {
    variety: "Variety",
    species: "Species",
    breed: "Breed",
    sex: "Sex",
    born: "Born",
    planted: "Planted",
    tag: "Ear tag / ID",
    make: "Make",
    model: "Model",
    serial: "Serial no.",
    hours: "Hours / km",
    size: "Size",
    count: "Count",
    row: "Row",
    treeNo: "Tree no.",
    health: "Health",
    startDate: "Start date",
    isGroup: "Is group",
    latestSample: "Latest sample",
    yieldTotal: "Yield total",
    yieldUnit: "Yield unit",
    expectedBirth: "Expected birth",
    expectedHarvest: "Expected harvest",
    lastHarvest: "Last harvest",
    nextService: "Next service",
    serviceInterval: "Service interval",
    weight: "Weight",
    category: "Category",
    quantity: "Quantity",
    unit: "Unit",
    supplier: "Supplier",
    unitCost: "Unit cost",
    minimumStock: "Minimum stock",
    bagSize: "Bag size",
    expiryDate: "Expiry date",
    plantDate: "Planted",
    expectedHarvestDate: "Expected harvest",
    lastHarvestDate: "Last harvest",
    birthDate: "Born",
    expectedBirthDate: "Expected birth",
    expectedButcherDate: "Expected butcher",
    purchaseDate: "Purchased",
    nextServiceDate: "Next service",
    serviceIntervalDays: "Service interval (days)",
    serviceIntervalHours: "Service interval (hours)",
    runningHours: "Running hours",
    fuelType: "Fuel type",
    equipmentType: "Equipment type",
    soil: "Soil",
    waterSource: "Water source",
    fishSpecies: "Fish species",
    groupCount: "Group count",
    areaValue: "Area",
    note: "Note",
    notes: "Notes",
    careScheduleEn: "Care schedule",
    careScheduleTh: "Care schedule",
  },
  // Money page redesign (2026-12-21): forecast, trend, groups, insights.
  moneySub: "What came in, what went out, and what you need next",
  moneyNowNote: "Money you have today",
  thisMonth: "This month",
  thisMonthIn: "Money in this month",
  thisMonthOut: "Money out this month",
  lastMonth: "Last month",
  net: "Net",
  netThisMonth: "Net {amount} this month",
  forecastNote: "If your plan happens",
  cashFlowForecast: "Cash flow forecast",
  planHint: "Planned = money you already know is coming in or going out. Add a future date to put it in the plan.",
  forecast1d: "1 day",
  forecast7d: "1 week",
  forecast30d: "1 month",
  forecast90d: "3 months",
  window1d: "next day",
  window7d: "next week",
  window30d: "next month",
  window90d: "next 3 months",
  forecastNeed: "You need {amount} for the {window}.",
  forecastShort: "You are short {amount} for the {window}.",
  forecastFirstShort: "You will be short {amount} on {date}.",
  forecastNoCosts: "No planned costs for the {window}.",
  forecastNoPlans: "No plans for the {window} yet.",
  forecastAfter: "Money left after this plan: {amount}",
  expectedIn: "Expected in",
  plannedOut: "Planned out",
  projectedBalance: "Projected balance",
  plannedItems: "Planned items",
  planExpense: "Plan expense",
  planEntryTitle: "Plan money in or out",
  planHelp: "Pick a future date. It shows in the forecast until that day.",
  planned: "Planned",
  forecastListEmpty: "No planned items in this period.",
  moneyTrend: "Money in and out, last 6 months",
  trendSummary: "This month: in {in}, out {out}, net {net}",
  groupByEnterprise: "Enterprise",
  groupByCategory: "Category",
  groupByAsset: "Asset",
  avgSixMonths: "6-month average",
  insights: "What stands out",
  changeUpPct: "Up {pct} ({amount})",
  changeDownPct: "Down {pct} ({amount})",
  changeUpAmt: "Up {amount}",
  changeDownAmt: "Down {amount}",
  sameAsLast: "Same as last month",
  vsLastMonth: "vs last month",
  aboveAvgPct: "Above average by {pct} ({amount})",
  belowAvgPct: "Below average by {pct} ({amount})",
  aboveAvgAmt: "Above average by {amount}",
  belowAvgAmt: "Below average by {amount}",
  sameAsAvg: "Same as 6-month average",
  groupName: "Group / activity (optional)",
  groupNamePlaceholder: "e.g. Livestock, Pond, Rice field",
  ownerUsername: "Owner username",
  ownerPassword: "Owner password",
  checkingRestore: "Checking backup…",
  typeRestoreConfirm: "Type RESTORE to confirm",
  typeRollbackConfirm: "Type ROLLBACK to confirm",
  typeAcceptConfirm: "Type ACCEPT to confirm",
  restoreActivated: "Restored copy is active. Reload the Hub and sign in again if asked.",
  restoreRolledBack: "Rolled back to the previous Hub copy.",
  restoreAccepted: "Restored copy accepted; old copy removed.",
  reloadHub: "Reload Hub",
  // d22 m3
  tasksUnavailable: "Tasks could not be loaded",
  plannedNotDone: "planned {date}, not marked done",
  backupChecking: "Checking the backup…",
  backupUnknown: "Backup state unknown",
  // d22 m2
  mapOutlineArea: "About {area} (from the outline)",
  mapTypedArea: "Typed {area}",
  // d22 m4
  pestsTitle: "Pests and diseases",
  pestsDraft: "Draft, not yet checked by an expert",
  pestKindInsect: "Insect",
  pestKindDisease: "Disease",
  pestKindOther: "Other",
  pestInSeason: "In season now",
  pestLook: "What you see",
  pestCheck: "Where to look",
  pestFirstSteps: "Do first (no chemicals)",
  pestAskHelp: "Ask for help",
  pestSources: "Sources",
};

type Dict = typeof en;

const th: Dict = {
  work: "งาน",
  animals: "สัตว์",
  crops: "พืช",
  mapPlaces: "แผนที่และสถานที่",
  placesEquipment: "สถานที่และเครื่องมือ",
  allItems: "ทุกรายการ",
  groupFarm: "ฟาร์ม",
  groupBusiness: "ธุรกิจ",
  record: "บันทึก",
  normalText: "ตัวหนังสือปกติ",
  resetSize: "ขนาดตัวอักษรปกติ", netTile: "คงเหลือเดือนนี้", netWeekBad: "สัปดาห์นี้เงินออกมากกว่าเงินเข้า {amount}", // 
  netMonthBad: "เดือนนี้เงินออกมากกว่าเงินเข้า {amount}", cashBelowZero: "เงินสดติดลบ ลองนับเงินสดหรือเพิ่มเงินเข้าที่ยังไม่ได้บันทึก", // 
  moneyInOut: "เงินเข้าและเงินออก", chartDay: "30 วันล่าสุด", chartMonth: "12 เดือนล่าสุด", chartYear: "3 ปีล่าสุด", // 
  soFar: "ถึงวันนี้", noRecords: "ไม่มีบันทึก", showAllEntries: "ดูในรายการด้านล่าง", thisPeriod: "ช่วงนี้", periodBefore: "ช่วงก่อนหน้า", // 
  sameLastYear: "ช่วงเดียวกันปีก่อน", sameDays: "ช่วงนี้ยังไม่จบ ช่วงก่อนหน้าจึงนับจำนวนวันเท่ากัน", // 
  outByGroup: "เงินออก มากที่สุดก่อน", inByGroup: "เงินเข้า มากที่สุดก่อน", netByGroup: "ผลลัพธ์: เข้าลบออก", // 
  moreThanBefore: "มากกว่าช่วงก่อนหน้า {amount}", lessThanBefore: "น้อยกว่าช่วงก่อนหน้า {amount}", sameAsBefore: "เท่ากับช่วงก่อนหน้า", // 
  noneInPeriod: "ไม่มีรายการในช่วงนี้", sortBy: "เรียงตาม", turnOrder: "กลับลำดับ", plannedToo: "วางแผนไว้: เข้า {in} ออก {out}", // 
  notInGroup: "ไม่ระบุกลุ่ม", period: "ช่วงเวลา", searchNote: "ค้นหาในหมายเหตุ", // 
  textSize: "ขนาดตัวอักษร", // 
  unitDay: "วัน", unitMonth: "เดือน", unitYear: "ปี", // 
  lastYearShort: "ปีก่อน", compareLastYear: "เทียบกับปีก่อน", // 
  noEarlierRecords: "ไม่มีข้อมูล", tapColumnHint: "แตะที่แท่งเพื่อดูเฉพาะช่วงนั้นด้านล่าง", // 
  unitWeek: "สัปดาห์", allPeriod: "ทั้งหมด", ownDates: "เลือกวันที่เอง", previousPeriod: "ช่วงก่อนหน้า", // 
  nextPeriod: "ช่วงถัดไป", clearFilters: "ล้างตัวกรอง", entryCount: "{n} รายการ", // 
  pageWord: "หน้า {n}", // 
  from: "จาก", to: "ถึง", allEntities: "ทั้งหมด", enterprise: "กลุ่มธุรกิจ", // 
  searchAll: "ค้นหาสัตว์ พืช งาน",
  nothingFound: "ไม่พบข้อมูล",
  due: "กำหนด",
  goodMorning: "สวัสดีตอนเช้า",
  goodAfternoon: "สวัสดีตอนบ่าย",
  goodEvening: "สวัสดีตอนเย็น",
  workToday: "งานวันนี้",
  doneOf: "เสร็จจาก",
  onTime: "ไม่มีงานเลยกำหนด",
  needsYou: "ต้องดูแลตอนนี้",
  allGood: "ตอนนี้ไม่มีเรื่องต้องจัดการ",
  checkFailed: "ไม่สามารถตรวจข้อมูลทั้งหมดได้", // 
  checkFailedSub: "อาจมีเรื่องที่ต้องดูแลขาดหายไป กด ลองอีกครั้ง", // 
  checkFailedShort: "ตรวจไม่ได้ — ลองอีกครั้ง", // 
  checking: "กำลังตรวจ…", // 
  lastChecked: "ตรวจสอบล่าสุด {time}", // 
  toCheck: "ต้องตรวจ",
  stockLow: "ใกล้หมด",
  stockExpiry: "วันหมดอายุ", // 
  expiresInDays: "เหลืออีก {n} วัน", // 
  expiredDaysAgo: "หมดอายุแล้ว {n} วัน", // 
  useItFirst: "ใช้ก่อน หรือเอาออก", // 
  holdBlocksWarning: "ยังเว้นระยะยา: ห้ามขาย ห้ามเชือด ห้ามเก็บเกี่ยว", // 
  canSellAfter: "ไม่ก่อน {date}", // 
  expiredOn: "หมดอายุเมื่อ {date}", // 
  itemsWithoutPrice: "{n} รายการยังไม่มีราคา", // 
  noMinimumSet: "ยังไม่ได้ตั้งขั้นต่ำ", // 
  stockLeft: "เหลือ",
  animalsCrops: "สัตว์และพืช",
  itemsGrowing: "ที่กำลังเลี้ยงหรือปลูก",
  latestPhotos: "รูปล่าสุด",
  noPhotosYet: "ถ่ายรูปตอนบันทึกงาน แล้วรูปจะแสดงที่นี่",
  noBackup: "ยังไม่มีข้อมูลสำรอง",
  oldBackup: "สำรองข้อมูลครั้งล่าสุดเกิน 2 วันแล้ว",
  backupWhy: "ข้อมูลสำรองช่วยเก็บบันทึกไว้หาก Hub เสีย",
  notKnownYet: "ยังไม่ทราบ", // 
  holdPastDate: "{name}: ยังห้ามขาย เลยวันที่กำหนด {days} วัน กรุณาตรวจ", // 
  holdToday: "{name}: ถึงวันที่กำหนดวันนี้ กรุณาตรวจ", // 
  holdNoDate: "{name}: ยังห้ามขายและไม่มีวันสิ้นสุด กรุณาตรวจ", // 
  checkHold: "ตรวจการห้ามขาย", // 
  pleaseCheck: "โปรดตรวจสอบ", // 
  pleaseCheckCount: "มี {n} รายการรอการตัดสินใจ", // 
  pleaseCheckWhy: "เงินจะยังไม่ถูกนับจนกว่าคุณจะตัดสินใจ", // 
  reviewIntro: "รายการเหล่านี้ถูกเก็บไว้ แต่เงินจะยังไม่ถูกนับจนกว่าคุณจะตัดสินใจ", // 
  reviewNone: "ไม่มีรายการที่ต้องตรวจสอบ", // 
  reviewManagersOnly: "เฉพาะเจ้าของหรือผู้จัดการเท่านั้นที่เปิดหน้านี้ได้", // 
  reviewHeld: "ยังไม่พ้นระยะเว้นยาตอนที่บันทึกรายการนี้", // 
  reviewHelper: "ผู้ช่วยเป็นคนบันทึกเงินรายการนี้", // 
  reviewAlreadySold: "สัตว์ตัวนี้มีการขายแล้ว อนุมัติเฉพาะเมื่อต้องการใช้รายการนี้แทน", // 
  reviewSecond: "รายการเดียวกันถูกแก้ไขสองครั้ง ให้อนุมัติรายการที่ถูกต้อง", // 
  reviewOwnerEdited: "มีการแก้ยอดเงินบน Hub แล้ว อนุมัติเฉพาะเมื่อยอดใหม่นี้ถูกต้อง", // 
  reviewCountsNow: "ยอดที่นับอยู่ตอนนี้: {amount}", // 
  reviewRecordedBy: "บันทึกโดย {name}", // 
  reviewUnknownPerson: "ไม่ทราบชื่อ", // 
  reviewMoneyIn: "เงินเข้า", // 
  reviewMoneyOut: "เงินออก", // 
  reviewApprove: "อนุมัติ", // 
  reviewReject: "ไม่นับเงิน", // 
  reviewApproved: "อนุมัติแล้ว นับเงินรายการนี้แล้ว", // 
  reviewRejected: "เก็บรายการไว้โดยไม่นับเงิน", // 
  phoneQuiet: "{name}: ไม่ได้รับข้อมูลจากมือถือ {days} วัน", // 
  phoneNeverSeen: "{name}: เชื่อมมือถือแล้ว ยังไม่ได้รับข้อมูล", // 
  seePhones: "ดูมือถือที่เชื่อมไว้", // 
  peopleToday: "คนวันนี้", // 
  peopleJobsToday: "วันนี้ {n} งาน", // 
  peopleLate: "เลยกำหนด {n}", // 
  nextHarvest: "เก็บเกี่ยวครั้งถัดไป", // 
  nextHarvestIn: "อีก {days} วัน", // 
  nextHarvestToday: "วันนี้", // 
  nextHarvestNone: "ยังไม่มีวันเก็บเกี่ยว", // 
  nextHarvestNoneWhy: "ใส่วันเก็บเกี่ยวที่คาดไว้ให้พืชหรือสัตว์", // 
  moneyThisMonth: "เดือนนี้", // 
  moneyMonthLine: "เข้า {in} · ออก {out} · สุทธิ {net}", // 
  seeAll: "ดูทั้งหมด",
  showMore: "แสดงเพิ่ม",
  showingCount: "แสดง {n} จาก {total}",
  today_jobs: "งานของวันนี้",
  belowLimit: "ต่ำกว่าเกณฑ์",
  aboveLimit: "สูงกว่าเกณฑ์",
  noItemsYet: "ยังไม่มีรายการ เพิ่มรายการแรกพร้อมรูปถ่าย",
  points: {
    ph: "ค่า pH",
    do_mg_l: "ออกซิเจนละลายน้ำ",
    do_lost: "ตัววัดออกซิเจน: ไม่มีสัญญาณ", // 
    do_falling: "ออกซิเจนลดลงเร็ว", // 
    offline: "ไม่มีสัญญาณ",
    temp1_c: "อุณหภูมิน้ำในบ่อ",
    temp2_c: "อุณหภูมิอากาศในโรงเรือน",
    tds_ppm: "TDS (ของแข็งละลายน้ำ)",
    ec_us_cm: "ค่าการนำไฟฟ้า (EC)",
    humidity_pct: "ความชื้นในโรงเรือน",
    soil_moisture: "ความชื้นดิน",
    tank_level_pct: "ระดับน้ำในแทงก์",
    pump_on: "ปั๊มน้ำ",
    flow_lpm: "อัตราการไหลของน้ำ",
    solar_battery_pct: "แบตเตอรี่โซลาร์",
    solar_watts: "ไฟฟ้าโซลาร์",
  },
  alertBelow: "ต่ำกว่า",
  pendingSync: "รอส่ง (ไม่มีสัญญาณ)",
  tooManyTries: "ใส่ผิดหลายครั้งเกินไป รอสักครู่ หรือติดต่อผู้จัดการ",
  savedOffline: "บันทึกไว้ในโทรศัพท์แล้ว จะส่งเมื่อมีสัญญาณ",
  alertAbove: "สูงกว่า",
  deviceOffline: "หยุดส่งข้อมูล",
  appName: "ฟาร์มีซ ฮับ", // 
  // display preferences // TH-REVIEW (all keys in this block)
  display: "การแสดงผล",
  theme: "ธีม",
  uiMode: "โหมดแสดงผล",
  modeDark: "มืด",
  modeLight: "สว่าง",
  modeSystem: "ตามระบบ",
// TH-REVIEW: theme names
  themeFarmeez: "ฟาร์มีซ",
  themePond: "น้ำเงินบ่อน้ำ",
  themeMango: "มะม่วง",
  themeOrchid: "กล้วยไม้",
  themeChalk: "ขาว-ดำ",
  themeFun: "สนุก",
  themeSongkran: "สงกรานต์",
  themeLoykrathong: "ลอยกระทง",
  themeNightmarket: "ตลาดนัด",
  themeMuaythai: "มวยไทย",
  themeFarmeezNote: "เขียวฟาร์ม ค่าเริ่มต้นของฟาร์มีซ",
  themePondNote: "น้ำเงินเข้มเหมือนน้ำในบ่อ",
  themeMangoNote: "ส้มทองอบอุ่น",
  themeOrchidNote: "ม่วงและชมพู",
  themeChalkNote: "ตัวหนังสือชัดที่สุด เหมาะกลางแดด",
  themeFunNote: "สีงานวัด ชมพู เขียวเทอร์คอยส์ เหลือง",
  themeSongkranNote: "น้ำใส สีฟ้าสดใส ชมพู เขียวอ่อน",
  themeLoykrathongNote: "คืนสีม่วง ทองแสงเทียน ชมพูบัว",
  themeNightmarketNote: "สีส้มนีออน ฟ้าใส ยามค่ำคืน",
  themeMuaythaiNote: "แดงเวที ทอง และน้ำเงินมุมเวที",
  defaultTheme: "ธีมเริ่มต้นของฟาร์ม",
  defaultUiMode: "โหมดเริ่มต้นของฟาร์ม",
  today: "วันนี้",
  overview: "ภาพรวม",
  logs: "บันทึกงาน", // 
  noLogs: "ยังไม่มีบันทึกงาน", // 
  largeText: "ตัวอักษรใหญ่", // 
  menu: "เมนู", // 
  minimumStock: "ขั้นต่ำ", // 
  board: "จอทีวี", // 
  boardTasks: "งานวันนี้", // 
  boardAlerts: "แจ้งเตือน", // 
  boardSensors: "เซนเซอร์", // 
  boardHint: "← → เปลี่ยนแผง · หมุนทุก 20 วินาที", // 
  boardOpenHint: "เปิดทีวีนี้ด้วยลิงก์จอทีวี: ตั้งค่า · โทรศัพท์ · จอทีวี", // 
  boardLoading: "กำลังโหลดข้อมูลฟาร์ม…", // 
  boardSetupTitle: "ยินดีต้อนรับสู่จอทีวี", // 
  boardSetupHint: "เพิ่มสัตว์ พืช เซนเซอร์ หรืองานในฮับ แล้วจอนี้จะแสดงเอง ไม่ต้องตั้งค่าอะไรตรงนี้", // 
  boardNeeds: "ต้องดูแลตอนนี้", // 
  boardAllGood: "ตอนนี้ทุกอย่างเรียบร้อย", // 
  boardTodayWork: "งานวันนี้", // 
  boardDoneWord: "เสร็จแล้ว", // 
  boardLate: "เลยกำหนด", // 
  boardPowerWater: "ไฟและน้ำ", // 
  boardNextHarvest: "เก็บเกี่ยวครั้งถัดไป", // 
  noHarvestSoon: "ยังไม่มีอะไรพร้อมเร็ว ๆ นี้", // 
  boardReadyNow: "พร้อมเก็บแล้ว", // 
  daysWord: "วัน", // 
  boardAnimals: "สัตว์", // 
  boardCrops: "พืช", // 
  boardPlaces: "สถานที่", // 
  boardUpdatedAt: "อัปเดต {t}", // 
  boardStockLeft: "เหลือ", // 
  boardBackupOld: "สำรองข้อมูลเก่าแล้ว", // 
  boardBackupOldWhy: "ไปสำรองข้อมูลใหม่ที่หน้าตั้งค่า", // 
  boardConnected: "เชื่อมต่อแล้ว", // 
  boardNotConnectedSince: "ไม่ได้เชื่อมต่อตั้งแต่ {t}", // 
  boardPaused: "หยุดชั่วคราว", // 
  boardRemoteHint: "OK หยุด · ← → เปลี่ยนจอ", // 
  boardAlarmDo: "ทำตอนนี้:", // 
  boardAlarmFirstStep: "ดูว่ามีอากาศผุดในถังทุกใบ แล้วตรวจสวิตช์ปั๊ม", // 
  boardAlarmPress: "กด OK บนรีโมทเพื่อบอกว่าจะไปดู สัญญาณเตือนจะหายเมื่อค่ากลับมาปกติ", // 
  boardAlarmAnswered: "แจ้งแล้วว่าจะไปดู สัญญาณเตือนจะคงอยู่จนกว่าค่าจะกลับมาปกติ", // 
  boardAlarmCount: "สัญญาณเตือนที่ {i} จาก {n} รายการ", // 
  boardCameraLive: "ภาพสด", // 
  boardCameraOff: "ไม่มีภาพ", // 
  boardTv: "จอทีวี", // 
  boardScreens: "จอที่แสดงบนทีวี", // 
  boardScreenFarm: "ฟาร์มวันนี้", // 
  boardScreenPower: "ไฟและน้ำ", // 
  boardScreenAnimals: "สัตว์และพืช", // 
  boardScreenCameras: "กล้อง", // 
  boardScreenWork: "งาน", // 
  boardScreenCrops: "พืช", // 
  boardScreenMap: "แผนที่", // 
  boardMoveUp: "เลื่อนขึ้น", // 
  boardMoveDown: "เลื่อนลง", // 
  boardNoCrops: "ยังไม่มีพืช", // 
  boardSeconds: "วินาทีต่อจอ", // 
  boardHideNames: "ซ่อนชื่อคนบนทีวี", // 
  boardNightDim: "หรี่จอตอนกลางคืน", // 
  boardSound: "เสียงเตือน", // 
  boardLinkHint: "สร้างลิงก์อ่านอย่างเดียวสำหรับทีวี แล้วเปิดในเบราว์เซอร์ของทีวี", // 
  makeBoardLink: "สร้างลิงก์จอทีวี", // 
  copyLink: "คัดลอกลิงก์", // 
  copied: "คัดลอกแล้ว", // 
  scan: "สแกน",
  items: "รายการ",
  tasks: "งาน",
  map: "แผนที่", // 
  calendar: "ปฏิทิน", // 
  sensors: "เซนเซอร์",
  settings: "ตั้งค่า",
  signIn: "เข้าสู่ระบบ",
  street: "ถนน", // 
  satellite: "ดาวเทียม", // 
  offlineTiles: "ไม่มีแผนที่ (ออฟไลน์): ยังเห็นขอบเขตฟาร์ม", // 
  farmPin: "ฟาร์ม", // 
  expectedHarvest: "คาดว่าจะเก็บเกี่ยว", // 
  expectedBirth: "คาดว่าจะคลอด", // 
  expectedButcher: "คาดว่าจะชำแหละ", // 
  sortFlip: "กลับลำดับ", sortNext: "งานถัดไป", sortOldest: "อายุมากก่อน", allTypes: "ทั้งหมด", // 
  phoneOff: "ยกเลิกการเชื่อมต่อ", phoneOffSure: "แตะอีกครั้งเพื่อยกเลิก", phoneStep1: "เปิด Farmeez Go บนโทรศัพท์", phoneStep2: "สแกนรหัสนี้ เท่านี้ก็เสร็จ", phoneBrowser: "ใช้เว็บเบราว์เซอร์แทน", doneThisWeek: "เสร็จสัปดาห์นี้", // 
  toChoose: "เลือกว่าจะเก็บข้อมูลใด", toChooseHint: "มีสองคนแก้รายการเดียวกันตอนที่โทรศัพท์ไม่มีสัญญาณ", chooseNow: "เลือกตอนนี้", // 
  dataBackup: "ข้อมูลและการสำรอง", backupSettings: "ตั้งค่าการสำรอง", noBackupYet: "ยังไม่มีข้อมูลสำรอง", backupGood: "ข้อมูลของคุณปลอดภัย", backupFailed: "สำรองข้อมูลครั้งล่าสุดไม่สำเร็จ", backupEvery: "ทุกวันเวลา {h}", downloadOne: "ดาวน์โหลดทีละรายการ (CSV)", // 
  extensionUpgradeFailed: "โปรแกรมเสริมบางตัวเริ่มทำงานหรืออัปเดตไม่สำเร็จ ข้อมูลฟาร์มยังปลอดภัย ให้รีสตาร์ท Hub หรือขอความช่วยเหลือ", // 
  restore: "กู้คืน", restoreFrom: "ย้อนกลับไปที่", restoreHint: "ทั้งฟาร์มจะกลับไปเป็นวันก่อนหน้า ระบบจะเก็บข้อมูลปัจจุบันไว้ก่อน จึงย้อนกลับได้", restoreNext: "ตรวจข้อมูลสำรองนี้", // 
  restoreNotSafe: "ข้อมูลสำรองนี้ไม่ผ่านการตรวจ ไม่มีอะไรเปลี่ยนแปลง", restoreReady: "ข้อมูลสำรองใช้ได้ จะย้อนกลับไปที่ {day} ไหม งานที่บันทึกหลังจากนั้นจะไม่อยู่", restoredTo: "ฟาร์มกลับไปเป็น {day} แล้ว", keepOrUndo: "ดูให้ทั่วก่อน แล้วเลือกเก็บไว้หรือย้อนกลับ", keepRestore: "เก็บไว้", undoRestore: "ย้อนกลับ", // 
  tomorrow: "พรุ่งนี้", dragHint: "ลากงานไปวันอื่นได้ บนโทรศัพท์ให้กดค้างก่อน", sameTime: "เวลาเดิม", moreJobs: "อีก {n}", // 
  jobMoved: "ย้ายไป {day} แล้ว", nothingNext: "ยังไม่มีแผน", inDays: "อีก {n} วัน", daysLate: "เลย {n} วัน", ageYears: "อายุ {n} ปี", ageMonths: "อายุ {n} เดือน", ageDays: "อายุ {n} วัน", plantedAgo: "ปลูกมาแล้ว {age}", spanYears: "{n} ปี", spanMonths: "{n} เดือน", spanDays: "{n} วัน", // 
  kindSections: { cattle: "วัวและควาย", pig: "หมู", poultry: "สัตว์ปีก", fish: "ปลา", goat: "แพะและแกะ", otherAnimals: "สัตว์อื่น ๆ", rice: "ข้าวและพืชไร่", fruit: "ไม้ผล", vegetable: "ผักและสมุนไพร", flower: "ดอกไม้", otherCrops: "พืชอื่น ๆ", land: "ที่ดิน", water: "แหล่งน้ำ", structure: "อาคาร", equipment: "อุปกรณ์", inventory: "ของในคลัง" } as Record<string, string>, // 
  serviceDue: "ครบกำหนดซ่อมบำรุง", // 
  nothingPlanned: "ไม่มีแผนงาน", // 
  signOut: "ออกจากระบบ",
  username: "ชื่อผู้ใช้",
  password: "รหัสผ่าน",
  pin: "PIN",
  enterPin: "ใส่ PIN ของคุณ",
  pinOrPassword: "PIN หรือรหัสผ่าน", // TH-REVIEW
  whoAreYou: "คุณคือใคร?",
  ownerLogin: "เข้าสู่ระบบด้วยรหัสผ่าน",
  back: "กลับ",
  listen: "ฟัง", // 
  save: "บันทึก",
  cancel: "ยกเลิก",
  add: "เพิ่ม",
  edit: "แก้ไข", // 
  undo: "เลิกทำ", // 
  archivedToast: "เก็บถาวรแล้ว", // 
  openTasks: "งานที่ค้างอยู่", // 
  photoGallery: "รูปภาพ", // 
  mapPosition: "ตำแหน่งบนแผนที่", // 
  itemCount: "รายการ", // 
  farmToday: "ฟาร์มวันนี้", // 
  lowStock: "ใกล้หมด", // 
  recentWork: "งานล่าสุด", // 
  openAlerts: "แจ้งเตือน", // 
  weather: "อากาศ", // 
  weatherNow: "ตอนนี้", // 
  boardFarm: "ฟาร์ม", // 
  recordWork: "บันทึกงาน", // 
  who: "ใคร", // 
  item: "รายการ", // 
  fromDate: "ตั้งแต่", // 
  toDate: "ถึง", // 
  edited: "แก้ไขแล้ว", // 
  amount: "จำนวน", // 
  done: "เสร็จแล้ว",
  markDone: "ทำเสร็จแล้ว",
  notes: "หมายเหตุ",
  photo: "รูปภาพ",
  takePhoto: "ถ่ายรูป",
  addPhoto: "เพิ่มรูป",
  quantity: "จำนวน",
  unit: "หน่วย",
  noTasks: "ไม่มีงานค้าง เยี่ยมมาก!",
  overdue: "เลยกำหนด",
  dueToday: "ครบกำหนดวันนี้",
  late: "เลยกำหนด", // 
  upcoming: "กำลังจะมาถึง", // 
  allTasks: "งานทั้งหมด",
  newTask: "งานใหม่",
  newSchedule: "งานประจำ",
  repeat: "ทำซ้ำ",
  daily: "ทุกวัน",
  weekly: "ทุกสัปดาห์",
  monthly: "ทุกเดือน",
  every: "ทุก ๆ",
  startDate: "วันเริ่ม",
  dueDate: "วันครบกำหนด",
  dueTime: "เวลา",
  assignee: "มอบหมายให้",
  anyone: "ใครก็ได้",
  title: "ชื่องาน",
  type: "ประเภท",
  name: "ชื่อ",
  fullNameRecords: "ชื่อ-นามสกุล (สำหรับบันทึก)", // 
  nickname: "ชื่อเล่น", // 
  nicknameHint: "แสดงบน Hub และ Go แทนชื่อจริง", // 
  nameTh: "ชื่อ (ภาษาไทย)",
  area: "พื้นที่",
  areas: "พื้นที่",
  data: "ข้อมูล", // 
  downloadAll: "ดาวน์โหลดทั้งหมด (ZIP)", // 
  none: "ไม่มี",
  details: "รายละเอียด",
  history: "ประวัติ",
  addLog: "บันทึกงาน",
  printLabel: "พิมพ์ป้าย QR",
  printLabels: "พิมพ์ป้าย",
  newItem: "เพิ่มรายการใหม่",
  search: "ค้นหา",
  archive: "เก็บเข้าคลัง",
  scanHint: "หันกล้องไปที่ป้าย QR",
  notFound: "ไม่พบรายการที่มีรหัสนี้",
  itemNotFound: "ไม่พบรายการนี้", // 
  backToItems: "กลับไปที่รายการ", // 
  noPermission: "ไม่มีสิทธิ์", // 
  itemManagerOnly: "เฉพาะผู้จัดการเท่านั้นที่เพิ่มหรือแก้ไขรายการได้", // 
  condition: "สภาพ", // 
  conditionHealthy: "ปกติ", // 
  conditionAttention: "ต้องดูแล", // 
  conditionMaintenanceDue: "ถึงกำหนดซ่อมบำรุง", // 
  workerUpdateTitle: "อัปเดตสภาพและหมายเหตุ", // 
  enterCode: "หรือพิมพ์รหัส",
  open: "เปิด",
  latest: "ค่าล่าสุด",
  alerts: "การแจ้งเตือน",
  noAlerts: "ไม่มีการแจ้งเตือน",
  // ── Hub feedback round 1, helper B (alerts) ──
  alertHandle: "จัดการ",
  alertWhatDid: "คุณทำอะไรไป?",
  alertActions: {
    checked: "ตรวจแล้ว",
    fixed: "แก้ไขแล้ว",
    changed_water: "เปลี่ยนน้ำแล้ว",
    cleaned_sensor: "ล้างเซนเซอร์แล้ว",
    ordered: "สั่งเพิ่มแล้ว",
    false_alarm: "แจ้งเตือนผิด",
    not_in_use: "เลิกใช้ตัววัดนี้: หยุดแจ้งเตือน",
    other: "อื่น ๆ",
  } as Record<string, string>, // 
  alertNotes: "บันทึก: เห็นอะไร ทำอะไร",
  alertHandledWaiting: "จัดการแล้ว รอค่าที่ปกติ",
  alertHandledBy: "จัดการโดย",
  alertSavedStillBad: "บันทึกแล้ว แต่ปัญหายังอยู่ จึงยังอยู่ในรายการ ถ้ายังไม่ดีขึ้น จะกลับขึ้นไปด้านบน",
  alertSavedClosed: "บันทึกแล้ว ค่ากลับมาปกติแล้ว ปิดการแจ้งเตือนแล้ว",
  alertPickOne: "เลือกสิ่งที่คุณทำ",
  alertSince: "ตั้งแต่",
  alarmNobodyWatching: "ตอนนี้ไม่มีตัววัดเฝ้าที่นี่", alarmGoing: "ฉันกำลังไปดู", alarmQuiet: "ปิดเสียงหน้าจอนี้ 2 นาที", // 
  alarmSoundOff: "เบราว์เซอร์ปิดเสียงอยู่ แตะที่นี่เพื่อเปิดเสียง", alarmUrgent: "ด่วน", alarmDoNow: "ทำตอนนี้:", alarmSince: "เริ่มเมื่อ {n} นาทีที่แล้ว", // 
  alarmOnWay: "{who}กำลังไปดู ตั้งแต่ {time}", alarmHandled: "{who}จัดการแล้วเมื่อ {time} รอค่าที่ปกติ", alarmNoOne: "ยังไม่มีใครรับเรื่อง", // 
  alarmCannotCheck: "ตรวจการแจ้งเตือนไม่ได้ ติดต่อฮับไม่ได้ กำลังลองใหม่", alarmSomebody: "มีคน", alarmFailed: "ยังไม่ได้บันทึก ติดต่อฮับไม่ได้ ลองอีกครั้ง", // 
  alertNoSignal: "ไม่มีสัญญาณ",
  alertLowStockWord: "ใกล้หมด",
  alertNowReading: "ค่าตอนนี้",
  taskDetails: "รายละเอียดงาน",
  taskDelete: "ลบงานนี้",
  taskDeleted: "ลบงานแล้ว",
  taskRestored: "นำงานกลับเข้ารายการแล้ว",
  taskAddItem: "เพิ่มรายการ",
  taskManagerOnly: "เฉพาะผู้จัดการที่แก้ไขหรือลบงานนี้ได้ คุณทำให้เสร็จได้",
  taskDoneView: "งานนี้เสร็จแล้ว ข้อมูลที่บันทึกไว้จะไม่เปลี่ยน",
  taskItemsNone: "ไม่มีรายการที่เชื่อมไว้",
  repeatTitle: "งานที่ทำซ้ำ",
  repeatNote: "การแก้ไขมีผลกับงานที่จะสร้างต่อจากนี้ งานที่อยู่ในรายการแล้วจะไม่เปลี่ยน",
  repeatStop: "หยุดทำซ้ำ",
  repeatStopNote: "จะไม่สร้างงานใหม่ งานที่อยู่ในรายการแล้วยังอยู่",
  repeatStart: "เริ่มทำซ้ำอีกครั้ง",
  repeatStopped: "หยุดแล้ว",
  repeatEnds: "สิ้นสุดวันที่ (ไม่บังคับ)",
  repeatEmpty: "ยังไม่มีงานที่ทำซ้ำ",
  repeatNext: "เริ่ม",
  repeatEdit: "แก้ไขงานประจำ",
  repeatDone: "บันทึกงานประจำแล้ว งานที่สร้างต่อจากนี้จะใช้รายละเอียดใหม่",
  byPerson: "ตามคน",
  workByPerson: "มุมมองงานตามคน",
  workByPersonHint: "จัดหน้างานตามคนทำงาน พร้อมใบงานสำหรับพิมพ์",
  doneToday: "เสร็จวันนี้",
  allPeople: "ทุกคน",
  handTo: "มอบให้",
  printDaySheet: "พิมพ์ใบงานประจำวัน",
  daySheet: "ใบงานประจำวัน",
  daySheetFor: "ใบงาน",
  noJobsForPerson: "ไม่มีงานสำหรับคนนี้",
  jobsInList: "งาน",
  earlierLate: "เลยกำหนด",
  workSheetTitle: "ใบงาน",
  workSheetDate: "วันที่",
  workSheetPerson: "ผู้ทำงาน",
  workSheetEmpty: "ไม่มีงานที่ต้องทำสำหรับคนนี้",
  tickBox: "ช่องทำเครื่องหมาย",
  sensorGood: "ปกติ",
  sensorWatch: "เฝ้าดู",
  sensorBad: "ผิดปกติ",
  sensorNoSignal: "ไม่มีสัญญาณ",
  sensorNoSignalSince: "ไม่มีสัญญาณตั้งแต่ {t}",
  sensorUpdatedNow: "อัปเดตเมื่อสักครู่",
  sensorUpdatedMin: "อัปเดต {n} นาทีที่แล้ว",
  sensorUpdatedHour: "อัปเดต {n} ชม. ที่แล้ว",
  sensorUpdatedDay: "อัปเดต {n} วันที่แล้ว",
  sensorLimits: "เกณฑ์",
  sensorNoLimits: "ยังไม่ได้ตั้งเกณฑ์",
  sensorTooLowBelow: "ต่ำกว่า {v}",
  sensorTooHighAbove: "สูงกว่า {v}",
  sensorLimitLow: "เกณฑ์ต่ำ",
  sensorLimitHigh: "เกณฑ์สูง",
  sensorSeverity: "เมื่อเกินเกณฑ์",
  sensorWarning: "เฝ้าดู",
  sensorCritical: "ผิดปกติ",
  sensorSaveLimits: "บันทึกเกณฑ์",
  sensorLimitsSaved: "บันทึกเกณฑ์แล้ว",
  sensorLimitsManagerOnly: "เฉพาะผู้จัดการตั้งเกณฑ์ได้",
  sensorDeviceName: "ชื่อเซนเซอร์",
  sensorPlace: "สถานที่",
  sensorNoPlace: "ไม่ระบุสถานที่",
  sensorSaveDevice: "บันทึกชื่อและสถานที่",
  sensorDeviceSaved: "บันทึกเซนเซอร์แล้ว",
  sensorPumpOn: "เปิด",
  sensorPumpOff: "ปิด",
  sensorNoSensors: "ยังไม่มีค่าจากเซนเซอร์ รันชุดเซนเซอร์ตัวอย่างบนฮับทดสอบก่อน",
  sensorChart24: "24 ชั่วโมง",
  sensorChart7: "7 วัน",
  sensorChart30: "30 วัน",
  sensorLogin: "ชื่อผู้ใช้เซนเซอร์", // 
  sensorLoginHint: "เซนเซอร์แต่ละตัวมีชื่อผู้ใช้ MQTT ของตัวเองได้ ใช้ส่งค่าของเซนเซอร์นี้ได้อย่างเดียว", // 
  sensorLoginExisting: "ชื่อผู้ใช้: {username}", // 
  sensorLoginReplaceNote: "สร้างชื่อผู้ใช้ใหม่แล้วรหัสผ่านเดิมของเซนเซอร์นี้จะใช้ไม่ได้", // 
  sensorLoginMake: "สร้างชื่อผู้ใช้สำหรับเซนเซอร์นี้", // 
  sensorLoginDone: "สร้างชื่อผู้ใช้ใหม่แล้ว รหัสผ่านจะแสดงครั้งนี้ครั้งเดียว", // 
  sensorLoginUsername: "ชื่อผู้ใช้", // 
  sensorLoginPassword: "รหัสผ่าน", // 
  sensorLoginTopic: "ส่งค่าที่หัวข้อ", // 
  workSheetCsv: "ดาวน์โหลด CSV",
  farmLogo: "โลโก้ฟาร์มสำหรับรายงาน",
  farmLogoHint: "ไฟล์ PNG หรือ JPEG (ไม่บังคับ) แสดงบนหัวรายงาน ถ้าไม่ใส่จะใช้โลโก้ Farmeez",
  removeFarmLogo: "ลบโลโก้ฟาร์ม",
  repeatStoppedNote: "จะไม่สร้างงานใหม่ งานที่อยู่ในรายการแล้วยังอยู่เหมือนเดิม",
  acknowledge: "รับทราบ",
  resolve: "แก้ไขแล้ว",
  devices: "อุปกรณ์",
  online: "ออนไลน์",
  offline: "ออฟไลน์",
  thresholds: "ค่าที่ต้องแจ้งเตือน",
  min: "ต่ำสุด",
  max: "สูงสุด",
  hours24: "24 ชม.",
  days7: "7 วัน",
  days30: "30 วัน",
  farmName: "ชื่อฟาร์ม",
  farmLocation: "ที่ตั้งฟาร์ม", // 
  noFarmLocation: "ตั้งที่ตั้งฟาร์มได้ที่หน้าตั้งค่า", // 
  latitude: "ละติจูด", // 
  longitude: "ลองจิจูด", // 
  language: "ภาษา",
  users: "คนงานและผู้ใช้",
  addPerson: "เพิ่มคน",
  role: "บทบาท",
  owner: "เจ้าของ",
  manager: "ผู้จัดการ",
  worker: "คนงาน",
  notifications: "การแจ้งเตือน",
  enableNotifications: "เปิดการแจ้งเตือน",
  testNotification: "ทดสอบ",
  notifOn: "เปิดการแจ้งเตือนบนโทรศัพท์นี้แล้ว",
  installHint: "บน iPhone: กด แชร์ → เพิ่มไปยังหน้าจอโฮม แล้วเปิด ฟาร์มีซ ฮับ จากหน้าจอโฮมเพื่ออนุญาตการแจ้งเตือน", // 
  backups: "สำรองข้อมูล",
  backupNow: "สำรองข้อมูลตอนนี้",
  backupFolder: "โฟลเดอร์ (ในที่เก็บสำรองข้อมูล)",
  backupHour: "เวลาสำรองข้อมูลทุกคืน",
  backupKeep: "จำนวนชุดที่เก็บไว้",
  lastBackup: "สำรองข้อมูลล่าสุด",
  certHint: "ติดตั้งครั้งเดียวในแต่ละเครื่อง เพื่อให้เปิดแอปได้โดยไม่มีคำเตือน",
  downloadCert: "ดาวน์โหลดใบรับรอง",
  // 
  phones: "โทรศัพท์", // 
  addPhone: "เพิ่มโทรศัพท์", // 
  pairCode: "รหัสจับคู่", // 
  pairCodeHint: "สแกนรหัสนี้ใน Farmeez Go หรือพิมพ์รหัสด้านล่าง", // 
  pairNewCode: "รหัสจับคู่ใหม่", // 
  pairMe: "ฉัน", // 
  pairFingerprint: "ลายนิ้วมือใบรับรองของ Hub (ใช้เทียบเมื่อพิมพ์ที่อยู่เอง)", // 
  pairCodeOr: "หรือพิมพ์รหัสนี้ในแอป", // 
  pairExpires: "รหัสหมดอายุ", // 
  revoke: "เพิกถอน", // 
  paired: "จับคู่แล้ว", // 
  phone: "โทรศัพท์", // 
  // 
  conflicts: "ความขัดแย้งการซิงค์", // 
  noConflicts: "ไม่มีความขัดแย้งที่ยังไม่แก้", // 
  resolveKeepServer: "ใช้ข้อมูลเซิร์ฟเวอร์", // 
  resolveUseClient: "ใช้ข้อมูลโทรศัพท์", // 
  conflictField: "ช่องข้อมูล", // 
  clientValue: "ค่าจากโทรศัพท์", // 
  serverValue: "ค่าจากเซิร์ฟเวอร์", // 
  freeSpace: "พื้นที่ว่าง", // 
  backupMount: "ตำแหน่งที่เก็บข้อมูลสำรอง", // 
  backupStale: "ข้อมูลสำรองล่าสุดเก่ากว่า 48 ชั่วโมง", // 
  lastSeen: "เห็นล่าสุด", // 
  setupTitle: "ตั้งค่าฟาร์มของคุณ",
  setupIntro: "สร้างบัญชีเจ้าของ แล้วค่อยเพิ่มคนงานภายหลัง",
  displayName: "ชื่อของคุณ",
  create: "สร้าง",
  error: "เกิดข้อผิดพลาด",
  offlineBanner: "ออฟไลน์: แสดงข้อมูลที่บันทึกไว้",
  noContactHub: "ติดต่อ Hub ไม่ได้ ตรวจว่าไฟและ Wi-Fi ทำงานอยู่ แล้วลองอีกครั้ง", // 
  hubProblem: "Hub ทำงานนั้นไม่สำเร็จ ลองอีกครั้ง", // 
  saved: "บันทึกแล้ว",
  logTypes: {
    activity: "งาน",
    observation: "สังเกตการณ์",
    feeding: "ให้อาหาร",
    input: "ใส่ปุ๋ย / วัสดุ",
    treatment: "รักษา / ให้ยา",
    harvest: "เก็บเกี่ยว",
    birth: "เกิด",
    death: "ตาย",
    slaughter: "เชือด",
    sale: "ขาย",
    maintenance: "ซ่อมบำรุง",
    movement: "ย้าย",
  },
  assetTypes: {
    plant: "พืช",
    animal: "สัตว์",
    equipment: "เครื่องมือ / ยานพาหนะ",
    structure: "อาคาร",
    land: "ที่ดิน",
    water: "แหล่งน้ำ",
    group: "กลุ่ม",
    inventory: "สินค้าคงคลัง", // 
  },
  // ---- helper A: work symbols and calendar views ----
  workKinds: {
    feeding: "ให้อาหาร",
    planting: "ปลูก",
    watering: "รดน้ำ",
    fertilizer: "ใส่ปุ๋ย",
    treatment: "ให้ยา",
    pruning: "ตัดแต่งกิ่ง", harvest: "เก็บเกี่ยว",
    birth: "ออกลูก",
    death: "ตาย",
    butchering: "ชำแหละ",
    sale: "ขาย",
    maintenance: "ซ่อม",
    movement: "ย้าย",
    check: "ตรวจดู",
    general: "งานอื่น",
  },
  symbolsMeaning: "สัญลักษณ์หมายถึงอะไร",
  symbolPlanned: "วันที่วางแผนไว้ (เส้นประ)",
  calDay: "วัน",
  calWeek: "สัปดาห์",
  calMonth: "เดือน",
  calPrev: "ก่อนหน้า",
  calNext: "ถัดไป",
  anyTime: "เวลาใดก็ได้",
  addWorkForDay: "เพิ่มงานของวันนี้",
  lateMark: "เลยกำหนด",
  doneMark: "เสร็จแล้ว",
  moreWork: "รายการ",
  workThisDay: "งานของวันนี้",
  nothingThisDay: "ไม่มีงานวันนี้",
  openDay: "เปิดดูวันนี้", // 
  c2Summary: "สรุป",
  c2Health: "สุขภาพ",
  c2Documents: "เอกสาร",
  c2Money: "การเงิน",
  c2Photos: "รูปภาพ",
  c2State: "สถานะ",
  c2Active: "ใช้งานอยู่",
  c2Archived: "เก็บถาวร",
  c2NextJob: "งานถัดไป",
  c2NoNextJob: "ไม่มีงานค้าง",
  c2Label: "ป้าย",
  c2NothingHere: "ยังไม่มีข้อมูล",
  c2NoDocuments: "ยังไม่มีเอกสาร",
  c2NoPhotos: "ยังไม่มีรูป",
  c2NoHistory: "ยังไม่มีการบันทึกงาน",
  c2LastWork: "ทำล่าสุด",
  c2Added: "เพิ่มเมื่อ",
  dtPage: "หน้า",
  farmSettings: "ข้อมูลฟาร์ม",
  on: "เปิด",
  off: "ปิด",
  addArea: "เพิ่มพื้นที่",
  noData: "ยังไม่มีข้อมูล",
  featureSwitchesLabel: "ฟีเจอร์",
  careTitle: "การดูแล",
  careDraft: "ฉบับร่าง ยังไม่ได้ตรวจโดยผู้เชี่ยวชาญ",
  careSource: "ที่มา: รายชื่อชนิดพันธุ์ของ Farmeez",
  careFeed: "อาหารและปุ๋ย",
  careWater: "น้ำ",
  careSpace: "ระยะห่าง",
  careTemp: "อุณหภูมิ",
  careDaysHarvest: "วันถึงเก็บเกี่ยว",
  careDaysBirth: "วันถึงคลอด",
  careWarnings: "สิ่งที่ต้องระวัง",
  careNoInfo: "ยังไม่มีข้อมูลการดูแลของชนิดนี้",
  careMedicine: "ไม่มีขนาดยาในหน้านี้ ปรึกษาหมอหรือเจ้าหน้าที่เกษตร",
  whereIsIt: "อยู่ตรงไหน",
  noPlace: "ยังไม่ได้กำหนดที่ตั้ง",
  setPlace: "กำหนดที่ตั้ง",
  row: "แถว",
  treeNo: "ต้นที่",
  plotView: "แปลนแปลง",
  findTree: "ค้นหาด้วยชื่อ รหัส หรือต้นที่",
  treeNotFound: "ไม่พบในแปลงนี้",
  openMap: "เปิดแผนที่",
  farmSketch: "ภาพฟาร์ม",
  position: "ตำแหน่ง",
  north: "น",
  locatorLoadError: "โหลดรายการในฟาร์มไม่สำเร็จ",
  retry: "ลองอีกครั้ง",
  featureSwitches: "ส่วนเสริมในหน้า",
  careCardSwitch: "แสดงการ์ดการดูแล",
  treeFinderSwitch: "ค้นหาแถวและต้นไม้",
  featureHint: "สวิตช์ทั้งฟาร์มสำหรับการ์ดการดูแล แปลนค้นหาแถว/ต้นไม้ และมุมมองงานตามคน",
  // Money and helpers.
  money: "การเงิน",
  cashOnHand: "เงินสดคงเหลือ",
  thisWeek: "สัปดาห์นี้",
  nextWeek: "สัปดาห์หน้า",
  forecast: "คาดการณ์สิ้นเดือน",
  moneyByGroup: "เงินเข้า-ออกตามกลุ่ม",
  csv: "CSV",
  moneySix: "เงินเข้าออก 6 เดือนล่าสุด",
  showNumbers: "ดูตัวเลข",
  moneyEntries: "รายการเงิน",
  addEntry: "เพิ่มรายการเงิน",
  countCash: "นับเงินสด",
  countNow: "บันทึกการนับเงินสด",
  countedCash: "เงินที่นับได้",
  entryRemoved: "ลบรายการเงินแล้ว",
  direction: "ทิศทาง",
  in: "รับเงิน",
  out: "จ่ายเงิน",
  day: "วันที่",
  category: "หมวด",
  note: "หมายเหตุ",
  remove: "ลบ",
  people: "ผู้ใช้",
  addHelper: "เพิ่มผู้ช่วย",
  resetPin: "ตั้ง PIN ใหม่",
  newPin: "PIN ใหม่",
  pinHint: "ตัวเลข 6 หลัก",
  pinChanged: "ตั้ง PIN ใหม่แล้ว",
  myAccount: "บัญชีของฉัน",
  account: "บัญชีผู้ใช้",
  active: "ใช้งาน",
  inactive: "ปิดใช้งาน",
  noHelpers: "ยังไม่มีผู้ช่วย",
  fields: {
    variety: "สายพันธุ์",
    species: "ชนิด",
    breed: "พันธุ์",
    sex: "เพศ",
    born: "วันเกิด",
    planted: "วันที่ปลูก",
    tag: "เบอร์หู / รหัส",
    make: "ยี่ห้อ",
    model: "รุ่น",
    serial: "หมายเลขเครื่อง",
    hours: "ชั่วโมง / กม.",
    size: "ขนาด",
    count: "จำนวน",
    row: "แถว",
    treeNo: "ต้นที่",
    health: "สุขภาพ",
    startDate: "วันเริ่ม",
    isGroup: "เป็นกลุ่ม",
    latestSample: "ตัวอย่างล่าสุด",
    yieldTotal: "ผลผลิตรวม",
    yieldUnit: "หน่วยผลผลิต",
    expectedBirth: "กำหนดคลอด",
    expectedHarvest: "กำหนดเก็บเกี่ยว",
    lastHarvest: "เก็บเกี่ยวล่าสุด",
    nextService: "บริการครั้งถัดไป",
    serviceInterval: "รอบบริการ",
    weight: "น้ำหนัก",
    category: "ประเภท",
    quantity: "ปริมาณ",
    unit: "หน่วย",
    supplier: "ผู้ขาย",
    unitCost: "ราคาต่อหน่วย",
    minimumStock: "ขั้นต่ำ",
    bagSize: "ขนาดกระสอบ",
    expiryDate: "วันหมดอายุ",
    plantDate: "วันที่ปลูก",
    expectedHarvestDate: "กำหนดเก็บเกี่ยว",
    lastHarvestDate: "เก็บเกี่ยวล่าสุด",
    birthDate: "วันเกิด",
    expectedBirthDate: "กำหนดคลอด",
    expectedButcherDate: "กำหนดเชือด",
    purchaseDate: "วันที่ซื้อ",
    nextServiceDate: "บริการครั้งถัดไป",
    serviceIntervalDays: "รอบบริการ (วัน)",
    serviceIntervalHours: "รอบบริการ (ชม.)",
    runningHours: "ชั่วโมงใช้งาน",
    fuelType: "ชนิดเชื้อเพลิง",
    equipmentType: "ประเภทเครื่องมือ",
    soil: "ชนิดดิน",
    waterSource: "แหล่งน้ำ",
    fishSpecies: "ชนิดปลา",
    groupCount: "จำนวนในกลุ่ม",
    areaValue: "พื้นที่",
    note: "หมายเหตุ",
    notes: "หมายเหตุ",
    careScheduleEn: "แผนดูแล",
    careScheduleTh: "แผนดูแล",
  },
  // Money page redesign (2026-12-21)
  moneySub: "เงินเข้า เงินออก และเงินที่ต้องใช้ต่อจากนี้",
  moneyNowNote: "เงินที่มีอยู่ตอนนี้",
  thisMonth: "เดือนนี้",
  thisMonthIn: "เงินเข้าเดือนนี้",
  thisMonthOut: "เงินออกเดือนนี้",
  lastMonth: "เดือนที่แล้ว",
  net: "คงเหลือ",
  netThisMonth: "คงเหลือเดือนนี้ {amount}",
  forecastNote: "ถ้าเป็นไปตามแผน",
  cashFlowForecast: "คาดการณ์เงินสด",
  planHint: "แผน = เงินที่รู้แน่ว่าจะเข้าหรือต้องจ่าย ลงวันที่ล่วงหน้าเพื่อใส่ไว้ในแผน",
  forecast1d: "1 วัน",
  forecast7d: "1 สัปดาห์",
  forecast30d: "1 เดือน",
  forecast90d: "3 เดือน",
  window1d: "1 วันข้างหน้า",
  window7d: "1 สัปดาห์ข้างหน้า",
  window30d: "1 เดือนข้างหน้า",
  window90d: "3 เดือนข้างหน้า",
  forecastNeed: "อีก {window} ต้องใช้เงิน {amount}",
  forecastShort: "อีก {window} ขาดเงิน {amount}",
  forecastFirstShort: "จะขาดเงิน {amount} วันที่ {date}", // 
  forecastNoCosts: "อีก {window} ยังไม่มีค่าใช้จ่ายที่วางแผนไว้",
  forecastNoPlans: "อีก {window} ยังไม่มีแผน",
  forecastAfter: "เงินคงเหลือหลังตามแผน: {amount}",
  expectedIn: "คาดว่าจะเข้า",
  plannedOut: "วางแผนจะจ่าย",
  projectedBalance: "ยอดคงเหลือคาดการณ์",
  plannedItems: "รายการที่วางแผนไว้",
  planExpense: "วางแผนรายจ่าย",
  planEntryTitle: "วางแผนเงินเข้า-ออก",
  planHelp: "เลือกวันที่ล่วงหน้า รายการจะแสดงในคาดการณ์จนถึงวันนั้น",
  planned: "วางแผนไว้",
  forecastListEmpty: "ไม่มีรายการที่วางแผนไว้ในช่วงนี้",
  moneyTrend: "เงินเข้า-ออก 6 เดือนล่าสุด",
  trendSummary: "เดือนนี้: เข้า {in} ออก {out} คงเหลือ {net}",
  groupByEnterprise: "กลุ่ม",
  groupByCategory: "หมวด",
  groupByAsset: "ทรัพย์สิน",
  avgSixMonths: "เฉลี่ย 6 เดือน",
  insights: "สิ่งที่ควรรู้",
  changeUpPct: "เพิ่มขึ้น {pct} ({amount})",
  changeDownPct: "ลดลง {pct} ({amount})",
  changeUpAmt: "เพิ่มขึ้น {amount}",
  changeDownAmt: "ลดลง {amount}",
  sameAsLast: "เท่าเดิมกับเดือนที่แล้ว",
  vsLastMonth: "จากเดือนที่แล้ว",
  aboveAvgPct: "สูงกว่าเฉลี่ย {pct} ({amount})",
  belowAvgPct: "ต่ำกว่าเฉลี่ย {pct} ({amount})",
  aboveAvgAmt: "สูงกว่าเฉลี่ย {amount}",
  belowAvgAmt: "ต่ำกว่าเฉลี่ย {amount}",
  sameAsAvg: "เท่าเดิมกับเฉลี่ย 6 เดือน",
  groupName: "กลุ่มงาน (ไม่บังคับ)",
  groupNamePlaceholder: "เช่น ปศุสัตว์, บ่อปลา, นาข้าว",
  ownerUsername: "ชื่อผู้ใช้เจ้าของ", // 
  ownerPassword: "รหัสผ่านเจ้าของ", // 
  checkingRestore: "กำลังตรวจไฟล์สำรอง…", // 
  typeRestoreConfirm: "พิมพ์ RESTORE เพื่อยืนยัน", // 
  typeRollbackConfirm: "พิมพ์ ROLLBACK เพื่อยืนยัน", // 
  typeAcceptConfirm: "พิมพ์ ACCEPT เพื่อยืนยัน", // 
  restoreActivated: "สำเนาที่กู้คืนใช้งานอยู่แล้ว โหลด Hub ใหม่และเข้าสู่ระบบอีกครั้งหากถูกถาม", // 
  restoreRolledBack: "ย้อนกลับไปใช้สำเนาเดิมของ Hub แล้ว", // 
  restoreAccepted: "ยอมรับสำเนาที่กู้คืนแล้ว ลบสำเนาเดิมออกแล้ว", // 
  reloadHub: "โหลด Hub ใหม่", // 
  // d22 m3
  tasksUnavailable: "โหลดรายการงานไม่สำเร็จ", // 
  plannedNotDone: "วางแผนไว้ {date} ยังไม่ปิดงาน", // 
  backupChecking: "กำลังตรวจสอบข้อมูลสำรอง…", // 
  backupUnknown: "ไม่ทราบสถานะข้อมูลสำรอง", // 
  // d22 m2
  mapOutlineArea: "ประมาณ {area} (จากขอบเขตที่วาด)", // 
  mapTypedArea: "พิมพ์ไว้ {area}", // 
  // d22 m4
  pestsTitle: "ศัตรูพืชและโรค",
  pestsDraft: "ฉบับร่าง ยังไม่ได้ตรวจโดยผู้เชี่ยวชาญ",
  pestKindInsect: "แมลง",
  pestKindDisease: "โรค",
  pestKindOther: "อื่นๆ",
  pestInSeason: "อยู่ในฤดูตอนนี้",
  pestLook: "สิ่งที่เห็น",
  pestCheck: "ดูที่ไหน",
  pestFirstSteps: "ทำก่อน (ไม่ใช้สารเคมี)",
  pestAskHelp: "ขอความช่วยเหลือ",
  pestSources: "แหล่งข้อมูล",
  // Crop plan
  cropPlan: "แผนเพาะปลูก", // 
  cropPlanDue: "วันครบกำหนด", // 
  cropPlanNoName: "พิมพ์ชื่อพืชหรือแปลงก่อน", // 
  cropPlanRepeatHalf: "การทำซ้ำต้องมีทั้งจำนวนวันและวันสุดท้าย", // 
  cropPlanRepeatLow: "ทำซ้ำได้อย่างน้อยทุก 2 วัน เพราะทำซ้ำทุก 1 วันจะได้งานเดิมซ้ำ", // 
  cropPlanRepeatOrder: "วันสุดท้ายของการทำซ้ำต้องไม่ก่อนวันของงาน", // 
  cropPlanCheckFailed: "ฮับไม่รับข้อมูลนี้:", // 
  cropPlanOneJob: "1 งาน", // 
  cropPlanFinished: "จบแผนแล้ว มี {n} งานที่ยังค้างอยู่ตามเดิม", // 
  cropPlanFinishedOne: "จบแผนแล้ว มี 1 งานที่ยังค้างอยู่ตามเดิม", // 
  cropPlanStopped: "หยุดแผนแล้ว งานในอนาคตที่ยังไม่เริ่มถูกลบ", // 
  cropPlanDayRange: "เลขวันต้องเป็นจำนวนเต็มตั้งแต่ 0 ถึง 365", // 
  cropPlanRepeatRange: "ค่าการทำซ้ำต้องเป็นจำนวนเต็มตั้งแต่ 0 ถึง 365", // 
  cropPlanManyActive: "มีมากกว่าหนึ่งแผนที่กำลังทำ แต่ละแผนแสดงด้านบน", // 
  cropPlanWhat: "ปลูกอะไร ที่ไหน", // 
  cropPlanJobs: "งานและเลขวัน", // 
  cropPlanDates: "ตรวจสอบวัน", // 
  cropPlanCropName: "ชื่อพืชหรือแปลง", // 
  cropPlanArea: "พื้นที่ (ไม่บังคับ)", // 
  cropPlanItem: "รายการ (ไม่บังคับ)", // 
  cropPlanStart: "วันเริ่ม", // 
  cropPlanJobTitle: "งาน", // 
  cropPlanJobType: "ประเภทงาน", // 
  cropPlanDay: "เลขวัน", // 
  cropPlanRepeatEvery: "ทำซ้ำทุก (วัน)", // 
  cropPlanRepeatUntil: "ทำซ้ำถึงเลขวัน", // 
  cropPlanAddLine: "เพิ่มงานอีก", // 
  cropPlanJobCount: "{n} งาน", // 
  cropPlanNoJobs: "เพิ่มอย่างน้อยหนึ่งงานที่มีชื่อและเลขวัน", // 
  cropPlanConfirm: "สร้างแผนนี้", // 
  cropPlanActive: "แผนที่กำลังทำ", // 
  cropPlanNextJob: "งานถัดไป", // 
  cropPlanJobsDone: "ทำแล้ว {done} จาก {total} งาน", // 
  cropPlanNoOpenJobs: "ไม่มีงานค้าง", // 
  cropPlanFinish: "จบแผน", // 
  cropPlanFinishAsk: "จบแผนนี้หรือไม่ งานที่ยังค้างจะอยู่ต่อตามเดิม", // 
  cropPlanStop: "หยุดแผน", // 
  cropPlanStopAsk: "หยุดแผนนี้หรือไม่ งานในอนาคตที่ยังไม่เริ่มจะถูกลบ งานที่ทำแล้วหรือเลยวันจะอยู่ต่อ", // 
  cropPlanEmpty: "ยังไม่มีแผนเพาะปลูก สร้างแผนแล้วงานจะไปโผล่ในรายการงาน", // 
  cropPlanStartNew: "สร้างแผนเพาะปลูก", // 
  cropPlanSecond: "ทำได้ทีละแผน", // 
  cropPlanBack: "ย้อนกลับ", // 
  cropPlanNext: "ถัดไป", // 
  cropPlanStep: "ขั้นที่ {n} จาก 3", // 
  cropPlanDateHint: "วันที่ {n} คือ {date}", // 
  cropPlanManagers: "เฉพาะเจ้าของหรือผู้จัดการสร้างแผนเพาะปลูกได้", // 
  // First run wizard
  firstRunLanguage: "ภาษา", // 
  firstRunLanguageHint: "เลือกภาษาสำหรับฟาร์มของคุณ เปลี่ยนได้ภายหลังในตั้งค่า", // 
  firstRunFarm: "ชื่อฟาร์มและบัญชีของคุณ", // 
  firstRunFarmPlaceholder: "เช่น ฟาร์มทอง", // 
  firstRunWhat: "คุณเลี้ยงอะไร", // 
  firstRunWhatHint: "เลือกสายพันธุ์ที่คุณเลี้ยง เปลี่ยนได้ภายหลังในตั้งค่า", // 
  firstRunWhatError: "โหลดรายการสายพันธุ์ไม่ได้", // 
  firstRunPeople: "คน", // 
  firstRunPeopleHint: "เพิ่มคนงานและผู้จัดการตอนนี้ หรือภายหลังในตั้งค่า", // 
  firstRunBackup: "ที่เก็บสำรองข้อมูล", // 
  firstRunBackupHint: "โฟลเดอร์ภายในตำแหน่งเก็บข้อมูลสำรอง เช่น farmeez", // 
  firstRunBackupInvalid: "ใช้ชื่อโฟลเดอร์ภายในตำแหน่งเก็บข้อมูลสำรอง เช่น farmeez", // 
  firstRunPhone: "เชื่อมโทรศัพท์", // 
  firstRunPhoneHint: "หลังจากนี้จะแสดงรหัสจับคู่สำหรับแอป Farmeez Go หรือดูได้อีกครั้งในตั้งค่า", // 
  firstRunPhoneQRNote: "รหัสหมดอายุใน 10 นาที เปิดแอปกดจับคู่", // 
  firstRunExample: "ฟาร์มตัวอย่าง", // 
  firstRunExampleHint: "ฟาร์มตัวอย่างเล็ก ๆ พร้อมสัตว์ พืช วัสดุ และงาน เพื่อให้ทุกหน้ามีอะไรให้ดู", // 
  addExampleFarm: "เพิ่มฟาร์มตัวอย่าง", // 
  exampleFarmAdded: "เพิ่มฟาร์มตัวอย่างแล้ว", // 
  exampleFarmNote: "มีป้ายว่าเป็นข้อมูลตัวอย่าง ลบได้ปุ่มเดียวในตั้งค่า โดยไม่กระทบข้อมูลจริง", // 
  exampleFarm: "ฟาร์มตัวอย่าง", // 
  exampleFarmRemove: "ลบฟาร์มตัวอย่าง", // 
  exampleFarmRemoved: "ลบฟาร์มตัวอย่างแล้ว ข้อมูลจริงไม่ถูกแตะต้อง", // 
  firstRunDone: "พร้อมแล้ว", // 
  firstRunDoneHint: "ตั้งค่าฟาร์มเสร็จแล้ว กด เริ่มต้น เพื่อเปิดใช้งาน", // 
  firstRunFixLater: "บางขั้นตอนต้องแก้ไขในตั้งค่า:", // 
  firstRunRequired: "กรอกช่องที่มีเครื่องหมายจำเป็นให้ครบ", // 
  firstRunUsernameInvalid: "ชื่อผู้ใช้: 2 ถึง 64 ตัว อักษร ตัวเลข จุด ขีด หรือขีดล่าง", // 
  firstRunAlreadySetUp: "ฮับนี้ตั้งค่าแล้ว เข้าสู่ระบบด้วยบัญชีเจ้าของ", // 
  firstRunSignIn: "ไปหน้าเข้าสู่ระบบ", // 
  firstRunSkip: "ข้ามขั้นตอนนี้", // 
  firstRunSkipHint: "ทำได้ภายหลังในตั้งค่า", // 
  firstRunNext: "ถัดไป", // 
  firstRunBack: "ย้อนกลับ", // 
  firstRunStart: "เริ่มต้น", // 
  firstRunCreating: "กำลังสร้าง...", // 
  skipped: "ข้ามแล้ว", // 
  usesPin: "เข้าสู่ระบบด้วย PIN", // 
  roleManager: "ผู้จัดการ", // 
  roleWorker: "คนงาน", // 
  backupPath: "โฟลเดอร์สำรองข้อมูล", // 
  generateQR: "สร้าง QR", // 
  backupLockPassword: "รหัสผ่านสำรองข้อมูล (ไม่บังคับ)", // 
  backupLockWarning: "ถ้าไม่มีรหัสผ่านนี้ ไม่มีใครเปิดไฟล์สำรองได้ แม้แต่เราเอง", // 
  backupLockedHint: "ไฟล์สำรองที่ล็อกไว้ต้องใช้รหัสผ่านก่อนกู้คืน", // 
  backupLocked: "ล็อกด้วยรหัสผ่าน", // 
  recoverySheet: "ใบช่วยกู้คืน", // 
  recoverySheetWhat: "เปิดหน้าที่พิมพ์ได้ ซึ่งมีรายการไฟล์สำรอง คำเตือนเรื่องรหัสผ่าน และวิธีกู้คืน โดยไม่แสดงรหัสผ่าน", // 
  recoverySheetPrint: "เปิดใบช่วยกู้คืนสำหรับพิมพ์", // 
  sensorLogins: "ชื่อผู้ใช้เซนเซอร์", // 
  sensorLoginsHint: "เซนเซอร์แต่ละตัวมีชื่อผู้ใช้ MQTT ของตัวเองได้ สร้างในหน้าเซนเซอร์ ใช้ส่งค่าของเซนเซอร์นั้นได้อย่างเดียว", // 
  sensorLoginsWarning: "สร้างชื่อผู้ใช้ใหม่แล้ว รหัสผ่านเดิมของเซนเซอร์นั้นจะหยุดใช้ทันที จากนั้นใส่ชื่อผู้ใช้ใหม่ที่เซนเซอร์", // 
  sensorLoginsOpen: "เปิดหน้าเซนเซอร์", // 
  help: "ช่วยเหลือ", // 
  helpIntro: "คู่มือสั้น ๆ สำหรับงานฟาร์ม 10 อย่าง เปิดได้โดยไม่ต้องใช้อินเทอร์เน็ต", // 
  helpAllJobs: "หน้าช่วยเหลือทั้งหมด", // 
  helpOpenScreen: "เปิดหน้านี้", // 
  helpNotFound: "ไม่พบหน้าช่วยเหลือ", // 
  helpSteps: "ขั้นตอน", // 
};

export const dictionaries = { en, th };
export type Lang = keyof typeof dictionaries;
export type Strings = Dict;

/** Languages offered by the language button, in button order. A third language: add its dictionary above, one entry here, one flag in ui/LangSwitch.tsx. */
export const LANGS: { code: Lang; label: string; name: string }[] = [
  { code: "th", label: "ไทย", name: "ภาษาไทย" },
  { code: "en", label: "EN", name: "English" },
];

export type ThemeName =
  | "farmeez" | "pond" | "mango" | "orchid" | "chalk"
  | "fun" | "songkran" | "loykrathong" | "nightmarket" | "muaythai";

export const THEME_NAMES: ThemeName[] = [
  "farmeez", "pond", "mango", "orchid", "chalk",
  "fun", "songkran", "loykrathong", "nightmarket", "muaythai",
];

/** Names saved before the six-theme set (and still sent by the phone app) map to the nearest new theme. */
const LEGACY_THEMES: Record<string, ThemeName> = {
  lotus: "orchid", rainforest: "farmeez", banana: "farmeez", bamboo: "farmeez", lemongrass: "farmeez", tea: "farmeez", paddy: "farmeez",
  durian: "mango", teak: "mango", soil: "mango", buffalo: "chalk", ocean: "pond", orean: "pond", sky: "pond",
  tuktuk: "fun",
};
export function asTheme(value: unknown): ThemeName | null {
  if (typeof value !== "string") return null;
  if (THEME_NAMES.includes(value as ThemeName)) return value as ThemeName;
  return LEGACY_THEMES[value] ?? null;
}
export type UiMode = "dark" | "light" | "system";
export const resolveMode = (m: UiMode): "dark" | "light" =>
  m === "system" ? (window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light") : m;

export const LangContext = createContext<{
  lang: Lang;
  s: Strings;
  setLang: (l: Lang) => void;
  theme: ThemeName;
  uiMode: UiMode;
  setTheme: (t: ThemeName) => void;
  setUiMode: (m: UiMode) => void;
}>({
  lang: "th",
  s: th,
  setLang: () => {},
  theme: "farmeez",
  uiMode: "dark",
  setTheme: () => {},
  setUiMode: () => {},
});

export const useT = () => useContext(LangContext);

/** Type-specific detail fields shown on the item form. */
export const DETAIL_FIELDS: Record<string, (keyof Dict["fields"])[]> = {
  plant: ["variety", "planted", "count", "row", "treeNo"],
  animal: ["species", "breed", "sex", "born", "tag"],
  equipment: ["make", "model", "serial", "hours"],
  structure: ["size"],
  land: ["size"],
  water: ["size"],
  group: ["species", "count"],
  inventory: ["category", "quantity", "unit", "supplier", "unitCost", "minimumStock", "bagSize", "expiryDate"],
};
