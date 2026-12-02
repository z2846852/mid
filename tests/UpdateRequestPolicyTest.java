package com.z2846852.notelight;

import java.net.URL;

public final class UpdateRequestPolicyTest {
    private static void verify(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        System.out.println("PASS " + description);
    }

    public static void main(String[] args) throws Exception {
        URL artifact = new URL("https://api.github.com/repos/z2846852/mid/actions/artifacts/123/zip");
        URL builds = new URL("https://api.github.com/repos/z2846852/mid/actions/runs");
        URL cdn = new URL("https://objects.githubusercontent.com/example/signed-artifact.zip");
        URL untrusted = new URL("https://untrusted.example.com/signed-artifact.zip");
        verify("application/octet-stream".equals(UpdateRequestPolicy.accept(new URL("https://api.github.com/repos/z2846852/mid/releases/assets/123"),true)), "Release asset binary media type");
        verify("application/vnd.github+json".equals(UpdateRequestPolicy.accept(artifact,true)), "Actions ZIP still uses JSON media type");
        verify("application/vnd.github+json".equals(UpdateRequestPolicy.accept(artifact)),
                "Artifact archive REST endpoint uses JSON API media type (prevents HTTP 415)");
        verify("application/vnd.github+json".equals(UpdateRequestPolicy.accept(builds)),
                "All GitHub API endpoints share the same Accept header");
        verify("*/*".equals(UpdateRequestPolicy.accept(cdn)),
                "Redirected signed ZIP accepts binary response");
        verify(UpdateRequestPolicy.sendCredential(artifact, 0),
                "PAT sent to initial authenticated API request");
        verify(!UpdateRequestPolicy.sendCredential(artifact, 1),
                "PAT not sent on subsequent redirects even to GitHub API");
        verify(!UpdateRequestPolicy.sendCredential(cdn, 1)
                        && !UpdateRequestPolicy.sendCredential(untrusted, 1),
                "PAT never sent to artifact CDN or third-party HTTPS hosts");
        verify(!UpdateRequestPolicy.sendCredential(new URL("http://api.github.com"), 0),
                "No PAT sent over HTTP");
    }
}
