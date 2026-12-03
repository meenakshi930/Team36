const form = document.querySelector('#student-form');
const list = document.querySelector('#student-list');
const emptyState = document.querySelector('#empty-state');
const message = document.querySelector('#form-message');

function renderStudents(students) {
    list.replaceChildren();
    emptyState.hidden = students.length > 0;

    students.forEach((student) => {
        const item = document.createElement('li');
        item.className = 'student';
        item.innerHTML = `
            <div class="student-details">
                <strong>${student.name}</strong>
                <span>${student.email} · ${student.course}</span>
            </div>
            <button class="delete" type="button" data-id="${student.id}">Delete</button>
        `;
        list.appendChild(item);
    });
}

async function loadStudents() {
    const response = await fetch('/api/students');
    renderStudents(await response.json());
}

form.addEventListener('submit', async (event) => {
    event.preventDefault();
    const payload = Object.fromEntries(new FormData(form));
    const response = await fetch('/api/students', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload)
    });

    if (response.ok) {
        form.reset();
        message.textContent = 'Student added.';
        await loadStudents();
    } else {
        message.textContent = 'Please enter a valid name, email, and course.';
    }
});

list.addEventListener('click', async (event) => {
    if (!event.target.matches('.delete')) return;
    await fetch(`/api/students/${event.target.dataset.id}`, { method: 'DELETE' });
    await loadStudents();
});

document.querySelector('#refresh-button').addEventListener('click', loadStudents);
loadStudents();
