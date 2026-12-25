# Navigation finds the enums in a screen's route (where a post was opened from, what a report is about) by their
# full name. A renamed or removed one crashes the app as soon as it opens, and only in shrunk builds.
-keep enum com.vyra.** { *; }
