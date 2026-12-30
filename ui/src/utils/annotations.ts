export interface AnnotationsForm {
  handleSubmit(): Promise<void>;
  customFormInvalid: boolean;
  specFormInvalid: boolean;
  annotations: Record<string, string>;
  customAnnotations: Record<string, string>;
}

export async function readAnnotations(form: AnnotationsForm | null) {
  if (!form) return;
  await form.handleSubmit();
  if (form.customFormInvalid || form.specFormInvalid) return;
  return { ...form.annotations, ...form.customAnnotations };
}
