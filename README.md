# feed-and-load

This repository allows to feed data into the EAM platform.

## Running the code

In Intellij IDEA, open the `FeedAndLoad` class and run it as a Java application. 
Make sure to configure the necessary VM options when running the application via `GatlingRunner`:

```
--add-opens java.base/java.lang=ALL-UNNAMED
--add-opens java.base/java.nio=ALL-UNNAMED
--add-opens java.base/java.util=ALL-UNNAMED
```
