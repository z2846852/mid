package com.z2846852.notelight;

import java.net.URL;

/** A pure-Java policy for GitHub REST requests and signed artifact redirects. */
final class UpdateRequestPolicy {
    private UpdateRequestPolicy() { }

    static boolean isGitHubApi(URL url) {
        return "https".equalsIgnoreCase(url.getProtocol())
                && "api.github.com".equalsIgnoreCase(url.getHost());
    }

    static String accept(URL url) {
        // GitHub's artifact ZIP endpoint is an API that redirects to binary content.
        return accept(url,false);
    }

    static String accept(URL url, boolean releaseBinary) {
        if(!isGitHubApi(url))return "*/*";
        if(releaseBinary && url.getPath().matches("/repos/z2846852/mid/releases/assets/[0-9]+"))return "application/octet-stream";
        return "application/vnd.github+json";
    }

    static boolean sendCredential(URL url, int redirectCount) {
        // Never leak the user's fine-grained PAT to an artifact CDN or redirect.
        return redirectCount == 0 && isGitHubApi(url);
    }
}
