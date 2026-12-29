package com.handymanhub.assessment;

/**
 * Assignments still to be done, and how many of them are past due: the same
 * definitions as the assessment backlog's open rows and their overdue flag.
 */
public record OpenAssignments(long open, long overdue) {}
