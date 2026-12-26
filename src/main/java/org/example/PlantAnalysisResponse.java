package org.example;

public class PlantAnalysisResponse {
    private String plantName;
    private String scientificName;
    private String characteristics;
    private String benefits;
    private boolean isPlant;
    private String notes;

    public PlantAnalysisResponse() {}

    public PlantAnalysisResponse(
            String plantName,
            String scientificName,
            String characteristics,
            String benefits,
            boolean isPlant,
            String notes
    ) {
        this.plantName = plantName;
        this.scientificName = scientificName;
        this.characteristics = characteristics;
        this.benefits = benefits;
        this.isPlant = isPlant;
        this.notes = notes;
    }

    // Getters y setters...
    public String getPlantName() { return plantName; }
    public void setPlantName(String plantName) { this.plantName = plantName; }

    public String getScientificName() { return scientificName; }
    public void setScientificName(String scientificName) { this.scientificName = scientificName; }

    public String getCharacteristics() { return characteristics; }
    public void setCharacteristics(String characteristics) { this.characteristics = characteristics; }

    public String getBenefits() { return benefits; }
    public void setBenefits(String benefits) { this.benefits = benefits; }

    public boolean isPlant() { return isPlant; }
    public void setPlant(boolean plant) { isPlant = plant; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
}