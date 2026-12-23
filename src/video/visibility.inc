bool Document::hidden() const {
  if (IsPageVisible()) {
    return false;
  }
  // Search: while a video plays with sound, the page isn't told that you left. Asked each time, so the page
  // hears the truth as soon as the video stops.
  if (GetFrame() &&
      base::CommandLine::ForCurrentProcess()->HasSwitch("search-background-video")) {
    for (HTMLVideoElement& video : Traversal<HTMLVideoElement>::DescendantsOf(*this)) {
      if (!video.paused() && !video.muted() && video.HasAudio()) {
        return false;
      }
    }
  }
  return true;
}
