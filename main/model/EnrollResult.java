package kz.invictus.model;

// enroll() нәтижесі: сабаққа жазылды ма, әлде күту тізіміне түсті ме
public enum EnrollResult {
  ENROLLED, // сабаққа жазылды
  WAITLISTED, // сабақ толы, күту тізіміне қосылды
  ALREADY_IN // бұрыннан жазылған немесе кезекте тұр
}
