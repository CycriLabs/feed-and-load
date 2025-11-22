package com.cycrilabs.eam;

import io.gatling.app.Gatling;

public class GatlingRunner {
    public static void main(final String[] args) {
        final String[] gatlingArgs = {
                "-s", "com.cycrilabs.eam.scenarios.CreatePersonsFeedScenario",
                "-rf", System.getProperty("user.dir") + "/target/gatling"
        };
        Gatling.main(gatlingArgs);
    }
}
