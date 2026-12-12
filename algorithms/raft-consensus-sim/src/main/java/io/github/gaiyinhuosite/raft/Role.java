package io.github.gaiyinhuosite.raft;

/** Raft server role. Leadership is volatile: a restart always comes back as a follower. */
public enum Role {
    FOLLOWER,
    CANDIDATE,
    LEADER
}
