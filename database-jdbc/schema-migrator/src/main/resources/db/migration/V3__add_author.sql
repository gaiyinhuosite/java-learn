ALTER TABLE books ADD COLUMN author VARCHAR(80);

/* seed a second row; the semicolon inside the string must stay in one statement */
INSERT INTO books (id, title, author) VALUES (2, 'notes; drafts', 'Lin');
