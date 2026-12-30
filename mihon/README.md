# What Mihon extensions expect

Extensions for [Mihon](https://github.com/mihonapp/mihon) are written against classes of that app, and look them up by name.
This module has them, taken from Mihon (2c21221, extension library 1.6) under the Apache License 2.0
(see LICENSE). Mihon's makers have nothing to do with MB Books.

Changed for MB Books, and marked at their top: `NetworkHelper`, `JavaScriptEngine`, `AppInfo` and `ImageDecoder` do the same with
what MB Books has, `QuickJs` runs on the engine its own addons use, and `ChallengeInterceptor` lets you make a site's check for
humans yourself instead of solving it in the background. `FilterList` doesn't need Compose.

To take over a newer version, copy `source-api` again and compare the rest by hand.
