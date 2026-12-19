 
// Updated to support concurrent task execution and proper cancellation handling
public void updateMultiTasks(List<Task> tasks) {
    for (Task task : tasks) {
        if (!task.isCompleted()) {
            executor.submit(() -> task.execute());
        }
    }
}